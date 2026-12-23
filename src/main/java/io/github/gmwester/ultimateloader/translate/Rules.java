package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.MemberInfo;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.link.Target;
import io.github.gmwester.ultimateloader.util.Files2;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.objectweb.asm.Type;

/**
 * Hand-written knowledge about things that were replaced by something else, as opposed to renamed.
 * The rules are written with Mojang's names. A rule only takes part when its left side exists in the
 * old game and its right side in the new one, so none of them has to say which versions it is for.
 */
public final class Rules {
    /** What to use instead, in the host's names. */
    static final class Use {
        enum Kind { NEW, METHOD, FIELD, NOTHING, SELF }

        final Kind kind;
        final MemberInfo member;
        final String owner;
        final String name;
        final String desc;
        /** What is called on the result, one after the other. */
        final List<Use> then = new ArrayList<>();

        Use(Kind kind, MemberInfo member, String owner, String name, String desc) {
            this.kind = kind;
            this.member = member;
            this.owner = owner;
            this.name = name;
            this.desc = desc;
        }

        boolean isStatic() {
            return kind == Kind.NEW || kind != Kind.NOTHING && kind != Kind.SELF && member.isStatic();
        }

        /** What it leaves behind, without what comes after it. */
        Type gives() {
            return kind == Kind.NEW ? Type.getObjectType(owner) : kind == Kind.FIELD ? Type.getType(desc) : Type.getReturnType(desc);
        }
    }

    private static final Use NOTHING = new Use(Use.Kind.NOTHING, null, "", "", "()V");
    private static final Use SELF = new Use(Use.Kind.SELF, null, "", "", "()V");

    /** A name, and the types in parentheses if there are any. */
    private static final Pattern STEP = Pattern.compile("([\\w/$<>]+)\\s*(\\([^)]*\\))?");
    private static final Map<String, String> KNOWN = new HashMap<>();

    static {
        for (String type : ("java/lang/String java/lang/Object java/lang/Integer java/lang/Boolean java/lang/Float java/lang/Double java/lang/Long java/lang/Class "
                + "java/lang/Runnable java/lang/Iterable java/util/List java/util/Map java/util/Set java/util/Collection java/util/Optional java/util/UUID "
                + "java/util/Random java/util/function/Function java/util/function/BiFunction java/util/function/Supplier java/util/function/Consumer "
                + "java/util/function/BiConsumer java/util/function/Predicate java/util/function/UnaryOperator java/util/concurrent/Executor "
                + "java/util/concurrent/CompletableFuture java/io/File java/nio/file/Path com/google/gson/JsonObject com/google/gson/JsonElement "
                + "com/google/common/collect/ImmutableMap com/google/common/collect/ImmutableList com/mojang/authlib/GameProfile com/mojang/brigadier/CommandDispatcher com/mojang/brigadier/context/CommandContext").split(" ")) {
            KNOWN.put(type.substring(type.lastIndexOf('/') + 1), type);
        }
    }

    private static final List<String> MATH = java.util.Arrays.asList("Matrix3f", "Matrix4f", "Matrix4fStack", "Quaternionf", "Vector3f", "Vector4f");

    private final Map<String, String> classes = new HashMap<>();
    private final Set<String> forced = new java.util.HashSet<>();
    /** By the old owner.name + desc. The first that fits is taken. */
    private final Map<String, List<Use>> members = new HashMap<>();
    /** By the two types with a {@code >} in between, in the host's names. */
    private final Map<String, Use> conversions = new HashMap<>();
    private final Set<String> guarded = new java.util.HashSet<>();
    /** New duties the game has for a class, and what does them for a mod that knows nothing about them. */
    private final Map<String, Use> duties = new HashMap<>();
    /** Methods the game no longer calls, and what it calls instead. */
    private final Map<String, List<Instead>> successors = new HashMap<>();
    /** What to give where the game wants something of a type and nobody has one. */
    private final Map<String, Use> defaults = new HashMap<>();
    private Shims.On shims;

    /** A method the game calls where it used to call another one that mods have written. */
    static final class Instead {
        final Use method;
        /** Values for what the old method took and the new one does not. */
        final List<Use> with = new ArrayList<>();

        Instead(Use method) {
            this.method = method;
        }
    }

    private final Set<String> skipped = new java.util.HashSet<>();
    private final Set<String> always = new java.util.HashSet<>();

    private Rules() {}

    /** How many of them take part between these two games. */
    int count() {
        return classes.size() + members.size() + conversions.size() + guarded.size() + duties.size() + successors.size() + defaults.size();
    }

    /** The rules inside this loader. */
    static String shipped() {
        try (InputStream in = Rules.class.getResourceAsStream("rules.txt")) {
            return new String(Files2.readAll(in), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("The loader file is damaged: rules.txt", e);
        }
    }

    /** The shipped rules for one pair of games. */
    public static Rules load(Set<String> oldNames, GameIndex old, NameMap toOld, Set<String> newNames, GameIndex now, NameMap toNew) {
        return parse(shipped(), Shims.shipped(), oldNames, old, toOld, newNames, now, toNew);
    }

    /**
     * @param toOld from Mojang's names for the old game to the names the mod uses
     * @param toNew from Mojang's names for the new game to the names the host uses
     */
    static Rules parse(String text, Shims shims, Set<String> oldNames, GameIndex old, NameMap toOld, Set<String> gameNames, GameIndex game, NameMap toNew) {
        Rules rules = new Rules();
        GameIndex now = new GameIndex(game.asSource(), shims);
        Set<String> newNames = new java.util.HashSet<>(gameNames);
        newNames.addAll(shims.names());
        rules.shims = shims.new On(now, toNew);
        Map<String, List<String>> oldShort = byShortName(oldNames);
        Map<String, List<String>> newShort = byShortName(newNames);
        int number = 0;
        for (String line : text.split("\\R")) {
            number++;
            int comment = line.indexOf('#');
            String rule = (comment < 0 ? line : line.substring(0, comment)).trim();
            if (rule.isEmpty()) continue;
            Side before = new Side(oldShort, old, toOld, null);
            Side after = new Side(newShort, now, toNew, rules.shims);
            if (rule.startsWith("guard ")) {
                for (Use use : resolve(rule.substring(6).trim(), before, number)) rules.guarded.add(use.owner + "." + use.name + use.desc);
                continue;
            }
            if (rule.startsWith("skip ")) {
                rules.skipped.add(rule.substring(5).trim());
                continue;
            }
            if (rule.startsWith("default ")) {
                String[] parts = rule.substring(8).split("->");
                if (parts.length != 2) throw new IllegalArgumentException("rules, line " + number + ": " + line);
                String type = find(parts[0].trim(), newShort);
                for (String option : type == null ? new String[0] : parts[1].split("\\|")) {
                    for (Use use : rules.usable(resolve(option.trim(), after, number))) rules.defaults.putIfAbsent(toNew.cls(type), use);
                }
                continue;
            }
            if (rule.startsWith("raw ")) {
                // For libraries, which are not part of the game's own file.
                String[] parts = rule.substring(4).split("->");
                if (parts.length != 2) throw new IllegalArgumentException("rules, line " + number + ": " + line);
                for (String option : parts[1].split("\\|")) {
                    for (Use use : rules.usable(resolve(option.trim(), after, number))) rules.members.computeIfAbsent(parts[0].trim(), k -> new ArrayList<>()).add(use);
                }
                continue;
            }
            if (rule.startsWith("implement ")) {
                String[] parts = rule.substring(10).split("->");
                List<Use> by = parts.length != 2 ? Collections.<Use>emptyList() : rules.usable(resolve(parts[1].trim(), after, number));
                if (parts.length != 2) throw new IllegalArgumentException("rules, line " + number + ": " + line);
                for (Use duty : by.isEmpty() ? by : resolve(parts[0].trim(), after, number)) rules.duties.put(duty.owner + "." + duty.name + duty.desc, by.get(0));
                continue;
            }
            if (rule.startsWith("override ")) {
                String[] parts = rule.substring(9).split("<-");
                if (parts.length != 2) throw new IllegalArgumentException("rules, line " + number + ": " + line);
                rules.override(parts[0].trim(), parts[1].split(" with "), before, after, number);
                continue;
            }
            boolean anyway = rule.startsWith("always ");
            if (anyway) rule = rule.substring(7).trim();
            boolean both = rule.contains("<->");
            String[] sides = rule.split(both ? "<->" : "->");
            if (sides.length != 2) throw new IllegalArgumentException("rules, line " + number + ": " + line);
            if (rule.startsWith("convert ")) {
                rules.convert(sides[0].substring(8).trim(), sides[1], after, number);
                continue;
            }
            boolean always = sides[0].startsWith("class! ");
            boolean cls = always || sides[0].startsWith("class ");
            String left = (always ? sides[0].substring(7) : cls ? sides[0].substring(6) : sides[0]).trim();
            for (int turn = 0; turn < (both ? 2 : 1); turn++) {
                String from = turn == 0 ? left : sides[1].trim();
                String to = turn == 0 ? sides[1].trim() : left;
                for (String one : from.split("\\|")) {
                    if (cls) rules.cls(one.trim(), to, always, old, now, oldShort, toOld, newNames, newShort, toNew);
                    else rules.member(one.trim(), to, before, after, anyway, number);
                }
            }
        }
        return rules;
    }

    private static final class Side {
        final Map<String, List<String>> byShortName;
        final GameIndex index;
        final NameMap names;

        /** For helpers, which may have been written with another name of the same class. */
        final Shims.On shims;

        Side(Map<String, List<String>> byShortName, GameIndex index, NameMap names, Shims.On shims) {
            this.byShortName = byShortName;
            this.index = index;
            this.names = names;
            this.shims = shims;
        }

        String desc(MemberInfo member) {
            return shims != null && member.owner.name.startsWith(Shims.PLACE) ? shims.realDesc(member.desc) : member.desc;
        }
    }

    private static Map<String, List<String>> byShortName(Set<String> names) {
        Map<String, List<String>> map = new HashMap<>();
        for (String name : names) map.computeIfAbsent(name.substring(name.lastIndexOf('/') + 1), k -> new ArrayList<>()).add(name);
        return map;
    }

    /**
     * Finds a class by its short name, or by the end of its path when the short name is not enough. The game's own
     * classes come before those of libraries. Null when it is not there, or when it is not clear which one is meant.
     */
    private static String find(String name, Map<String, List<String>> byShortName) {
        String found = null;
        int several = 0;
        for (String full : byShortName.getOrDefault(name.substring(name.lastIndexOf('/') + 1), Collections.<String>emptyList())) {
            if (!full.equals(name) && !full.endsWith("/" + name)) continue;
            if (found != null && isGame(found) && !isGame(full)) continue;
            several = found == null || !isGame(found) && isGame(full) ? 1 : several + 1;
            found = full;
        }
        if (several == 0 && Shims.ALIASES.containsKey(name)) {
            List<String> renamed = byShortName.getOrDefault(Shims.ALIASES.get(name), Collections.<String>emptyList());
            return renamed.size() == 1 ? renamed.get(0) : null;
        }
        return several == 1 ? found : null;
    }

    private static boolean implementsOne(GameIndex classes, String name, String itf) {
        ClassInfo info = classes.get(name);
        return info != null && info.interfaces.stream().anyMatch(i -> i.endsWith("/" + itf));
    }

    private static boolean isGame(String name) {
        return name.startsWith("net/minecraft/") || name.startsWith("com/mojang/");
    }

    private void cls(String from, String to, boolean always, GameIndex was, GameIndex is, Map<String, List<String>> oldShort, NameMap toOld, Set<String> newNames, Map<String, List<String>> newShort,
            NameMap toNew) {
        int bracket = from.indexOf('(');
        String old = find(bracket < 0 ? from : from.substring(0, bracket), oldShort);
        if (old == null) return;
        if (bracket < 0 ? newNames.contains(old) : !implementsOne(was, old, from.substring(bracket + 1, from.length() - 1)) || implementsOne(is, old, from.substring(bracket + 1, from.length() - 1))) return;
        for (String option : to.split("\\|")) {
            String there = find(option.trim(), newShort);
            if (there != null && (!there.startsWith(Shims.PLACE) || shims.works(there, "<clinit>", "()V") || !shims.has(there, "<clinit>"))) {
                classes.put(toOld.cls(old), toNew.cls(there));
                if (always) forced.add(toOld.cls(old));
                return;
            }
        }
    }

    /** {@code to} is the new type, a colon, and how to get there. */
    private void convert(String from, String to, Side now, int number) {
        String[] parts = to.split(":");
        if (parts.length != 2) throw new IllegalArgumentException("rules, line " + number + ": a colon is missing");
        String have = find(from, now.byShortName);
        boolean primitive = parts[0].trim().matches("boolean|int|long|float|double");
        String need = primitive ? parts[0].trim() : find(parts[0].trim(), now.byShortName);
        if (have == null || need == null) return;
        List<Use> uses = usable(resolve(parts[1].trim(), now, number));
        if (!uses.isEmpty()) conversions.put(now.names.cls(have) + ">" + (primitive ? need : now.names.cls(need)), uses.get(0));
    }

    private void override(String gone, String[] now, Side old, Side next, int number) {
        for (Use method : resolve(now[0].trim(), next, number)) {
            Instead instead = new Instead(method);
            for (int i = 1; i < now.length; i++) {
                for (String value : now[i].split(",(?![^(]*\\))")) instead.with.addAll(usable(resolve(value.trim(), next, number)));
            }
            for (Use left : resolve(gone, old, number)) successors.computeIfAbsent(left.owner + "." + left.name + left.desc, k -> new ArrayList<>()).add(instead);
        }
    }

    /** Leaves out helpers that this version of the game has no use for. */
    private List<Use> usable(List<Use> uses) {
        List<Use> left = new ArrayList<>();
        for (Use use : uses) {
            boolean works = !isShim(use) || shims.works(use.member.owner.name, use.member.name, use.member.desc);
            for (Use next : use.then) works &= !isShim(next) || shims.works(next.member.owner.name, next.member.name, next.member.desc);
            if (works) left.add(use);
        }
        return left;
    }

    private static boolean isShim(Use use) {
        return use.member != null && use.member.desc.startsWith("(") && use.member.owner.name.startsWith(Shims.PLACE);
    }

    /** What to give where something of this type is wanted and there is none, or null. */
    Use otherwise(String type) {
        return defaults.get(type);
    }

    Shims.On shims() {
        return shims;
    }

    /** What does a duty the mod does not know of, or null. */
    Use duty(String owner, String name, String desc) {
        return duties.get(owner + "." + name + desc);
    }

    /** What the game calls now instead of a method that mods may have written. */
    List<Instead> successors(String owner, String name, String desc) {
        return successors.getOrDefault(owner + "." + name + desc, Collections.<Instead>emptyList());
    }

    /** How to turn one type into another, or null. */
    Use conversion(String from, String to) {
        return conversions.get(from + ">" + to);
    }

    /** Whether a mod's own method, written {@code class.method}, does nothing but refuse versions it does not know. */
    boolean isSkipped(String method) {
        return skipped.contains(method);
    }

    /** Whether the host may turn a call down with an exception that should not stop the game. */
    boolean isGuarded(String owner, String name, String desc) {
        return guarded.contains(owner + "." + name + desc);
    }

    private void member(String from, String to, Side old, Side now, boolean anyway, int number) {
        List<Use> uses = new ArrayList<>();
        for (String option : to.split("\\|")) {
            if (option.trim().equals("nothing")) uses.add(NOTHING);
            else if (option.trim().equals("this")) uses.add(SELF);
            else uses.addAll(usable(resolve(option.trim(), now, number)));
        }
        if (uses.isEmpty()) return;
        for (Use left : resolve(from, old, number)) {
            members.computeIfAbsent(left.owner + "." + left.name + left.desc, k -> new ArrayList<>()).addAll(uses);
            if (anyway) always.add(left.owner + "." + left.name + left.desc);
        }
    }

    /** Whether the rules for a method hold although the host has it. */
    boolean isAlways(String owner, String name, String desc) {
        return always.contains(owner + "." + name + desc);
    }

    /** Every member a side of a rule stands for, in the names of its game's user. Empty when there is none. */
    private static List<Use> resolve(String text, Side side, int number) {
        boolean makes = text.startsWith("new ");
        // Dots inside parentheses do not count.
        String[] steps = (makes ? text.substring(4).trim() : text).split("\\.(?![^(]*\\))");
        List<Use> found = new ArrayList<>();
        Matcher first = STEP.matcher(steps[0].trim());
        if (!first.matches() || !makes && (steps.length < 2 || first.group(2) != null)) throw new IllegalArgumentException("rules, line " + number + ": " + text);
        String owner = find(first.group(1), side.byShortName);
        if (owner == null) return found;
        if (makes) found.addAll(resolve(owner, "<init>" + (first.group(2) == null ? "" : first.group(2)), side, number));
        else found.addAll(resolve(owner, steps[1].trim(), side, number));
        for (int i = makes ? 1 : 2; i < steps.length; i++) {
            List<Use> longer = new ArrayList<>();
            for (Use use : found) {
                MemberInfo last = use.then.isEmpty() ? use.member : use.then.get(use.then.size() - 1).member;
                Type gives = last.name.equals("<init>") ? Type.getObjectType(last.owner.name) : last.desc.startsWith("(") ? Type.getReturnType(last.desc) : Type.getType(last.desc);
                if (gives.getSort() != Type.OBJECT) continue;
                for (Use next : resolve(gives.getInternalName(), steps[i].trim(), side, number)) {
                    Use both = new Use(use.kind, use.member, use.owner, use.name, use.desc);
                    both.then.addAll(use.then);
                    both.then.add(next);
                    longer.add(both);
                }
            }
            found = longer;
        }
        return found;
    }

    private static List<Use> resolve(String owner, String text, Side side, int number) {
        Matcher m = STEP.matcher(text);
        if (!m.matches()) throw new IllegalArgumentException("rules, line " + number + ": " + text);
        List<Use> found = new ArrayList<>();
        ClassInfo info = side.index.get(owner);
        if (info == null) return found;
        String name = m.group(1);
        boolean makes = name.equals("<init>");
        if (!makes && m.group(2) == null) {
            for (ClassInfo above : side.index.lineage(owner)) {
                MemberInfo field = above.fields.get(name);
                if (field == null) continue;
                Target there = side.names.field(field.owner.name, name, field.desc);
                if (there != null) found.add(new Use(Use.Kind.FIELD, field, there.owner, there.name, there.desc));
                return found;
            }
        }
        List<String> types = m.group(2) == null ? null : types(m.group(2), side);
        if (m.group(2) != null && types == null) return found;
        for (ClassInfo above : makes ? Collections.singletonList(info) : side.index.lineage(owner)) {
            for (MemberInfo method : above.methodsNamed(name)) {
                String desc = side.desc(method);
                if (types != null && !types.equals(descriptors(desc))) continue;
                Target there = side.names.method(above.name, name, desc);
                if (there != null) found.add(new Use(makes ? Use.Kind.NEW : Use.Kind.METHOD, method, there.owner, there.name, there.desc));
            }
            if (!found.isEmpty()) break;
        }
        return found;
    }

    private static List<String> descriptors(String desc) {
        List<String> list = new ArrayList<>();
        for (Type type : Type.getArgumentTypes(desc)) list.add(type.getDescriptor());
        return list;
    }

    /** Returns null when one of the types does not exist in this game. */
    private static List<String> types(String text, Side side) {
        List<String> list = new ArrayList<>();
        String inner = text.substring(1, text.length() - 1).trim();
        if (inner.isEmpty()) return list;
        for (String part : inner.split(",")) {
            String type = part.trim();
            StringBuilder desc = new StringBuilder();
            while (type.endsWith("[]")) {
                desc.append('[');
                type = type.substring(0, type.length() - 2).trim();
            }
            int primitive = java.util.Arrays.asList("boolean", "byte", "char", "short", "int", "long", "float", "double").indexOf(type);
            if (primitive >= 0) {
                desc.append("ZBCSIJFD".charAt(primitive));
            } else {
                String full = KNOWN.containsKey(type) ? KNOWN.get(type) : find(type, side.byShortName);
                if (full == null && MATH.contains(type)) full = "org/joml/" + type; // the old game's libraries are not at hand
                if (full == null) return null;
                desc.append('L').append(full).append(';');
            }
            list.add(desc.toString());
        }
        return list;
    }

    /** The class that took over from one that is gone, or null. */
    String cls(String old) {
        return classes.get(old);
    }

    /** Whether another class takes the place of this one even though the host has one that seems to be the same. */
    boolean isForced(String old) {
        return forced.contains(old);
    }

    List<Use> method(String owner, String name, String desc) {
        return members.getOrDefault(owner + "." + name + desc, Collections.<Use>emptyList());
    }

    List<Use> field(String owner, String name, String desc) {
        return members.getOrDefault(owner + "." + name + desc, Collections.<Use>emptyList());
    }
}
