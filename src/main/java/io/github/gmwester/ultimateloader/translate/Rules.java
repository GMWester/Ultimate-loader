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
        enum Kind { NEW, METHOD, FIELD }

        final Kind kind;
        final MemberInfo member;
        final String owner;
        final String name;
        final String desc;

        Use(Kind kind, MemberInfo member, String owner, String name, String desc) {
            this.kind = kind;
            this.member = member;
            this.owner = owner;
            this.name = name;
            this.desc = desc;
        }
    }

    private static final Pattern MEMBER = Pattern.compile("(new\\s+)?([\\w/$]+)(?:\\.([\\w<>]+))?\\s*(\\([^)]*\\))?");
    private static final Map<String, String> KNOWN = new HashMap<>();

    static {
        for (String type : ("java/lang/String java/lang/Object java/lang/Integer java/lang/Boolean java/lang/Float java/lang/Double java/lang/Long java/lang/Class "
                + "java/lang/Runnable java/lang/Iterable java/util/List java/util/Map java/util/Set java/util/Collection java/util/Optional java/util/UUID "
                + "java/util/Random java/util/function/Function java/util/function/BiFunction java/util/function/Supplier java/util/function/Consumer "
                + "java/util/function/BiConsumer java/util/function/Predicate java/util/function/UnaryOperator java/util/concurrent/Executor "
                + "java/util/concurrent/CompletableFuture java/io/File java/nio/file/Path com/google/gson/JsonObject com/google/gson/JsonElement "
                + "com/mojang/authlib/GameProfile com/mojang/brigadier/CommandDispatcher com/mojang/brigadier/context/CommandContext").split(" ")) {
            KNOWN.put(type.substring(type.lastIndexOf('/') + 1), type);
        }
    }

    private final Map<String, String> classes = new HashMap<>();
    /** By the old owner.name + desc. The first that fits is taken. */
    private final Map<String, List<Use>> members = new HashMap<>();

    private Rules() {}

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
        return parse(shipped(), oldNames, old, toOld, newNames, now, toNew);
    }

    /**
     * @param toOld from Mojang's names for the old game to the names the mod uses
     * @param toNew from Mojang's names for the new game to the names the host uses
     */
    static Rules parse(String text, Set<String> oldNames, GameIndex old, NameMap toOld, Set<String> newNames, GameIndex now, NameMap toNew) {
        Rules rules = new Rules();
        Map<String, List<String>> oldShort = byShortName(oldNames);
        Map<String, List<String>> newShort = byShortName(newNames);
        int number = 0;
        for (String line : text.split("\\R")) {
            number++;
            int comment = line.indexOf('#');
            String rule = (comment < 0 ? line : line.substring(0, comment)).trim();
            if (rule.isEmpty()) continue;
            boolean both = rule.contains("<->");
            String[] sides = rule.split(both ? "<->" : "->");
            if (sides.length != 2) throw new IllegalArgumentException("rules, line " + number + ": " + line);
            boolean cls = sides[0].startsWith("class ");
            String left = (cls ? sides[0].substring(6) : sides[0]).trim();
            for (int turn = 0; turn < (both ? 2 : 1); turn++) {
                String from = turn == 0 ? left : sides[1].trim();
                String to = turn == 0 ? sides[1].trim() : left;
                for (String one : from.split("\\|")) {
                    if (cls) rules.cls(one.trim(), to, oldShort, toOld, newNames, newShort, toNew);
                    else rules.member(one.trim(), to, new Side(oldShort, old, toOld), new Side(newShort, now, toNew), number);
                }
            }
        }
        return rules;
    }

    private static final class Side {
        final Map<String, List<String>> byShortName;
        final GameIndex index;
        final NameMap names;

        Side(Map<String, List<String>> byShortName, GameIndex index, NameMap names) {
            this.byShortName = byShortName;
            this.index = index;
            this.names = names;
        }
    }

    private static Map<String, List<String>> byShortName(Set<String> names) {
        Map<String, List<String>> map = new HashMap<>();
        for (String name : names) map.computeIfAbsent(name.substring(name.lastIndexOf('/') + 1), k -> new ArrayList<>()).add(name);
        return map;
    }

    /** Finds a class by its short name, or by the end of its path when the short name is not enough. Null when it is not there. */
    private static String find(String name, Map<String, List<String>> byShortName) {
        String found = null;
        for (String full : byShortName.getOrDefault(name.substring(name.lastIndexOf('/') + 1), Collections.<String>emptyList())) {
            if (!full.equals(name) && !full.endsWith("/" + name)) continue;
            if (found != null) return null;
            found = full;
        }
        return found;
    }

    private void cls(String from, String to, Map<String, List<String>> oldShort, NameMap toOld, Set<String> newNames, Map<String, List<String>> newShort, NameMap toNew) {
        String old = find(from, oldShort);
        if (old == null || newNames.contains(old)) return;
        for (String option : to.split("\\|")) {
            String there = find(option.trim(), newShort);
            if (there != null) {
                classes.put(toOld.cls(old), toNew.cls(there));
                return;
            }
        }
    }

    private void member(String from, String to, Side old, Side now, int number) {
        List<Use> uses = new ArrayList<>();
        for (String option : to.split("\\|")) uses.addAll(resolve(option.trim(), now, number));
        if (uses.isEmpty()) return;
        for (Use left : resolve(from, old, number)) {
            members.computeIfAbsent(left.owner + "." + left.name + left.desc, k -> new ArrayList<>()).addAll(uses);
        }
    }

    /** Every member a side of a rule stands for, in the names of its game's user. Empty when there is none. */
    private static List<Use> resolve(String text, Side side, int number) {
        Matcher m = MEMBER.matcher(text);
        if (!m.matches() || m.group(1) == null && m.group(3) == null) throw new IllegalArgumentException("rules, line " + number + ": " + text);
        List<Use> found = new ArrayList<>();
        String owner = find(m.group(2), side.byShortName);
        ClassInfo info = owner == null ? null : side.index.get(owner);
        if (info == null) return found;
        boolean makes = m.group(1) != null;
        String name = makes ? "<init>" : m.group(3);
        if (!makes && m.group(4) == null) {
            for (ClassInfo above : side.index.lineage(owner)) {
                MemberInfo field = above.fields.get(name);
                if (field == null) continue;
                Target there = side.names.field(field.owner.name, name, field.desc);
                if (there != null) found.add(new Use(Use.Kind.FIELD, field, there.owner, there.name, there.desc));
                return found;
            }
        }
        List<String> types = m.group(4) == null ? null : types(m.group(4), side);
        if (m.group(4) != null && types == null) return found;
        for (ClassInfo above : makes ? Collections.singletonList(info) : side.index.lineage(owner)) {
            for (MemberInfo method : above.methodsNamed(name)) {
                if (types != null && !types.equals(descriptors(method.desc))) continue;
                Target there = side.names.method(above.name, name, method.desc);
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

    List<Use> method(String owner, String name, String desc) {
        return members.getOrDefault(owner + "." + name + desc, Collections.<Use>emptyList());
    }

    List<Use> field(String owner, String name, String desc) {
        return members.getOrDefault(owner + "." + name + desc, Collections.<Use>emptyList());
    }
}
