package io.github.gmwester.ultimateloader.translate;

import static org.objectweb.asm.Opcodes.*;

import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.MemberInfo;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.link.Target;
import io.github.gmwester.ultimateloader.util.Json;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Prepares mixins, the changes mods make to the game's own classes. Each change names its spot in
 * writing. Those names are translated and looked up in the real game, and a change whose spot is
 * gone is taken out, because Mixin itself would give up on the whole class or crash. Changes that
 * only reach into a class are turned into ordinary code, which {@link ClassRewriter} can adapt.
 *
 * <p>Everything stays in the mod's old names here, except the written ones.
 */
final class MixinRewriter {
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    private static final String ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;";
    private static final String INVOKER = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
    /** How many steps may have taken the place of one for the place still to be clear. */
    private static final int FEW = 5;
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";
    private static final String OPERATION_WRAPPER = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
    private static final java.util.regex.Pattern LAMBDA = java.util.regex.Pattern.compile("lambda\\$.*\\$\\d+");
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String[] LISTS = {"mixins", "client", "server"};
    /** A mod that replaces a method brings a version of the old one. Below this the game's own is left alone, as the two no longer mean the same. */
    private static final double STILL_THE_SAME = 0.85;
    /** How many calls before and after a place say where it is. */
    private static final int NEAR = 6;

    static final class Result {
        final Map<String, byte[]> classes = new LinkedHashMap<>();
        final Map<String, byte[]> resources = new LinkedHashMap<>();
        /** Helpers that are called from what was added. */
        final Set<String> shims = new java.util.TreeSet<>();
        /** The mod's own members that have to follow the name of a game member: {@code owner.name + desc} to new name. */
        final Map<String, String> renamed = new HashMap<>();
    }

    private final String modId;
    private final String home;
    private final NameMap names;
    private final GameIndex source;
    private final GameIndex host;
    private final Shapes shapes;
    private CallHandlers calls;
    private final Notes notes;
    private final Map<String, ClassNode> targets = new HashMap<>();
    /** Accessor interfaces and the plain interfaces that replace them. */
    private final Map<String, String> replaced = new HashMap<>();
    /** Interfaces that classes of the game would have got from mixins that cannot be used here. */
    private final Set<String> lost = new HashSet<>();
    /** Methods of mixins that read a field which has become something else. By class, with their shape. */
    private final Map<String, Set<String>> hollow = new HashMap<>();
    private final Map<String, ClassNode> helpers = new HashMap<>();
    /** Fabric's version of Mixin lets handlers into places where the original does not. */
    private final boolean interfaces;
    private final boolean constructors;
    private Result result;
    private Rules rules;
    private Set<String> unwanted = Collections.emptySet();
    private Map<String, byte[]> originals = Collections.emptyMap();
    /** Classes of the game the mod was made for, as far as they were looked at. */
    private final Map<String, ClassNode> olds = new HashMap<>();
    /** Why the change that is being looked at does not fit. For whoever works on this loader. */
    private String why = "";
    private boolean adapted;
    private boolean otherGame;

    MixinRewriter(String modId, NameMap names, GameIndex source, GameIndex host, Notes notes) {
        this.modId = modId;
        this.home = "ultimateloader/duck/" + modId.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_]", "_") + "/";
        this.names = names;
        this.source = source;
        this.host = host;
        this.shapes = new Shapes(host, ClassRewriter.home(modId) + "Gone");
        this.notes = notes;
        boolean original = host.get("org/spongepowered/asm/mixin/MixinEnvironment") != null && host.get("org/spongepowered/asm/mixin/FabricUtil") == null;
        ClassInfo features = host.get("org/spongepowered/asm/mixin/MixinEnvironment$Feature");
        this.constructors = !original;
        this.interfaces = !original || features != null && features.fields.containsKey("INJECTORS_IN_INTERFACE_MIXINS");
    }

    MixinRewriter rules(Rules rules) {
        this.rules = rules;
        shapes.rules(rules);
        return this;
    }

    /** @param is whether the mod was made for another version of the game, and not only for another loader */
    MixinRewriter otherGame(boolean is) {
        otherGame = is;
        return this;
    }

    /** Mixins to leave out although they would fit. */
    MixinRewriter without(Set<String> mixins) {
        unwanted = mixins;
        return this;
    }

    /** Those that have no place on Forge and NeoForge. */
    static Set<String> notOnForge() {
        Set<String> names = new HashSet<>();
        try (java.io.InputStream in = MixinRewriter.class.getResourceAsStream("not-on-forge.txt")) {
            for (String line : new String(io.github.gmwester.ultimateloader.util.Files2.readAll(in), StandardCharsets.UTF_8).split("\\R")) {
                String name = line.replaceAll("#.*", "").trim();
                if (!name.isEmpty()) names.add(name);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException("The loader file is damaged: not-on-forge.txt", e);
        }
        return names;
    }

    /** Whether a place was found that is not exactly the one written down. */
    boolean adapted() {
        return adapted;
    }

    Result rewrite(Collection<String> configs, Map<String, byte[]> classes, Map<String, byte[]> resources) {
        result = new Result();
        result.classes.putAll(classes);
        originals = classes;
        Map<String, byte[]> made = new HashMap<>();
        calls = new CallHandlers(modId, shapes, made);
        result.resources.putAll(resources);
        findLost(configs, resources);
        for (String file : configs) {
            byte[] content = resources.get(file);
            if (content == null) continue;
            try {
                Map<String, Object> config = Json.parseObject(new String(content, StandardCharsets.UTF_8));
                config(config, resources);
                result.resources.put(file, Json.write(config).getBytes(StandardCharsets.UTF_8));
            } catch (IllegalArgumentException | ClassCastException e) {
                notes.remark("Its mixin file " + file + " is broken (" + e.getMessage() + ").");
            }
        }
        if (!replaced.isEmpty()) followReplaced();
        result.classes.putAll(made);
        result.shims.addAll(shapes.shims);
        return result;
    }

    /** Looks through all mixins before any is changed, since one can rely on what another adds. */
    private void findLost(Collection<String> configs, Map<String, byte[]> resources) {
        Set<String> given = new HashSet<>();
        for (String file : configs) {
            byte[] content = resources.get(file);
            if (content == null) continue;
            Map<String, Object> config;
            try {
                config = Json.parseObject(new String(content, StandardCharsets.UTF_8));
            } catch (IllegalArgumentException e) {
                continue;
            }
            Map<?, ?> refmap = refmap(config.get("refmap"), resources);
            for (String list : LISTS) {
                for (Object name : list(config.get(list))) {
                    String internal = pack(config) + name.toString().replace('.', '/');
                    byte[] mixin = result.classes.get(internal);
                    if (mixin == null) continue;
                    ClassNode node = new ClassNode();
                    new ClassReader(mixin).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    AnnotationNode annotation = find(node.invisibleAnnotations, node.visibleAnnotations, MIXIN);
                    if (annotation == null) continue;
                    Object known = refmap.get(internal);
                    Work work = new Work(node, known instanceof Map ? (Map<?, ?>) known : Collections.emptyMap());
                    for (Object type : list(value(annotation, "value"))) target(work, ((Type) type).getInternalName());
                    for (Object text : list(value(annotation, "targets"))) target(work, written(work, text));
                    Set<String> hollows = hollows(work);
                    boolean promise = false;
                    for (String i : node.interfaces) promise |= isPromised(i, hollows);
                    hollow.put(node.name, hollows);
                    (work.from.isEmpty() || promise ? lost : given).addAll(node.interfaces);
                }
            }
        }
        lost.removeAll(given);
    }

    /** Whether an interface of the mod has one of these methods. */
    private boolean isPromised(String itf, Set<String> methods) {
        byte[] content = methods.isEmpty() ? null : result.classes.get(itf);
        return content != null && ClassInfo.read(content).methods.keySet().stream().anyMatch(methods::contains);
    }

    /** Methods that would read nothing, because the field they are about has another kind of content now. */
    private Set<String> hollows(Work work) {
        Set<String> found = new HashSet<>();
        if (work.from.size() != 1 || host.get(work.to.get(0)) == null) return found;
        Set<String> fields = new HashSet<>();
        for (FieldNode field : work.node.fields) {
            if (find(field.visibleAnnotations, field.invisibleAnnotations, SHADOW) == null) continue;
            String name = work.known(withoutPrefix(field.name, null));
            Selector selector = Selector.parse(name);
            Target there = names.field(work.from.get(0), selector == null ? name : selector.name, field.desc);
            MemberInfo now = there == null ? null : host.field(work.to.get(0), there.name, there.desc);
            if (now == null) continue;
            Type wanted = Type.getType(names.desc(field.desc));
            Type have = Type.getType(now.desc);
            if (!shapes.converts(have, wanted) && !Shapes.maybeAs(have, wanted)) fields.add(field.name);
        }
        if (fields.isEmpty()) return found;
        for (boolean again = true; again; ) {
            again = false;
            for (MethodNode method : work.node.methods) {
                if (found.contains(method.name + method.desc)) continue;
                for (AbstractInsnNode insn : method.instructions) {
                    boolean reads = insn.getOpcode() == GETFIELD && ((FieldInsnNode) insn).owner.equals(work.node.name) && fields.contains(((FieldInsnNode) insn).name);
                    boolean calls = insn instanceof MethodInsnNode && ((MethodInsnNode) insn).owner.equals(work.node.name)
                            && found.contains(((MethodInsnNode) insn).name + ((MethodInsnNode) insn).desc);
                    if (!reads && !calls) continue;
                    found.add(method.name + method.desc);
                    again = true;
                    break;
                }
            }
        }
        return found;
    }

    private static String written(Work work, Object target) {
        return work.known(target.toString()).replaceAll("^L|;$", "").replace('.', '/');
    }

    private static String pack(Map<String, Object> config) {
        return config.get("package") == null ? "" : config.get("package").toString().replace('.', '/') + "/";
    }

    /** Whether a handler treats something of the game as if it had one of the lost interfaces. */
    private boolean needsLost(ClassNode node, MethodNode method) {
        if (hollow.getOrDefault(node.name, Collections.<String>emptySet()).contains(method.name + method.desc)) return true;
        return !lost.isEmpty() && relies(method, new HashSet<String>());
    }

    /** Whether code treats something as one of the lost interfaces, or calls code of the mod that does. */
    private boolean relies(MethodNode method, Set<String> seen) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof TypeInsnNode && insn.getOpcode() == CHECKCAST && lost.contains(((TypeInsnNode) insn).desc)) return true;
            if (!(insn instanceof MethodInsnNode)) continue;
            MethodInsnNode call = (MethodInsnNode) insn;
            if (lost.contains(call.owner)) return true;
            for (Type type : Type.getArgumentTypes(call.desc)) {
                if (type.getSort() == Type.OBJECT && lost.contains(type.getInternalName())) return true;
            }
            if (call.getOpcode() != INVOKESTATIC || !result.classes.containsKey(call.owner) || !seen.add(call.owner + "." + call.name + call.desc)) continue;
            ClassNode helper = helpers.computeIfAbsent(call.owner, name -> {
                ClassNode node = new ClassNode();
                new ClassReader(result.classes.get(name)).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                return node;
            });
            for (MethodNode called : helper.methods) {
                if (called.name.equals(call.name) && called.desc.equals(call.desc) && relies(called, seen)) return true;
            }
        }
        return false;
    }

    private void config(Map<String, Object> config, Map<String, byte[]> resources) {
        String pack = pack(config);
        Map<?, ?> refmap = refmap(config.remove("refmap"), resources);
        config.put("required", false);
        config.remove("minVersion");
        level(config);
        Map<String, Object> injectors = new LinkedHashMap<>();
        if (config.get("injectors") instanceof Map) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) config.get("injectors")).entrySet()) injectors.put(entry.getKey().toString(), entry.getValue());
        }
        injectors.put("defaultRequire", 0);
        config.put("injectors", injectors);
        // Forge and NeoForge add methods to the game that are not there on Fabric, and some mixins do the same.
        config.remove("overwrites");
        for (String list : LISTS) {
            if (!(config.get(list) instanceof List)) continue;
            List<Object> kept = new ArrayList<>();
            for (Object name : (List<?>) config.get(list)) {
                String internal = pack + name.toString().replace('.', '/');
                byte[] content = result.classes.get(internal);
                if (content == null) continue;
                if (unwanted.contains(internal)) { // the host does it itself
                    result.classes.remove(internal);
                    continue;
                }
                Object known = refmap.get(internal);
                if (mixin(internal, content, known instanceof Map ? (Map<?, ?>) known : Collections.emptyMap())) kept.add(name);
            }
            config.put(list, kept);
        }
    }

    /** Mixin refuses a file that is meant for a newer Java than it has heard of. */
    private void level(Map<String, Object> config) {
        ClassInfo levels = host.get("org/spongepowered/asm/mixin/MixinEnvironment$CompatibilityLevel");
        Object wanted = config.get("compatibilityLevel");
        if (levels == null || wanted == null || levels.fields.containsKey(wanted.toString()) || !wanted.toString().matches("JAVA_\\d+")) return;
        int highest = 0;
        for (String known : levels.fields.keySet()) {
            if (known.matches("JAVA_\\d+")) highest = Math.max(highest, Integer.parseInt(known.substring(5)));
        }
        if (highest > 0) config.put("compatibilityLevel", "JAVA_" + highest);
    }

    private static Map<?, ?> refmap(Object file, Map<String, byte[]> resources) {
        byte[] content = file == null ? null : resources.get(file.toString());
        if (content == null) return Collections.emptyMap();
        try {
            Object mappings = Json.parseObject(new String(content, StandardCharsets.UTF_8)).get("mappings");
            return mappings instanceof Map ? (Map<?, ?>) mappings : Collections.emptyMap();
        } catch (IllegalArgumentException e) {
            return Collections.emptyMap();
        }
    }

    /** One mixin class at work. */
    private final class Work {
        final ClassNode node;
        final Map<?, ?> refmap;
        /** The classes it changes, in old and new names. */
        final List<String> from = new ArrayList<>();
        final List<String> to = new ArrayList<>();

        Work(ClassNode node, Map<?, ?> refmap) {
            this.node = node;
            this.refmap = refmap;
        }

        String known(String text) {
            Object mapped = refmap.get(text);
            return mapped == null ? text : mapped.toString();
        }

        void drop(String what) {
            notes.add(Notes.Kind.MIXIN, node.name + "." + what + (why.isEmpty() ? "" : " - " + why));
        }
    }

    private boolean because(String reason) {
        why = reason;
        return true;
    }

    /** Returns whether the class stays a mixin. */
    private boolean mixin(String name, byte[] content, Map<?, ?> refmap) {
        ClassNode node = new ClassNode();
        new ClassReader(content).accept(node, 0);
        AnnotationNode mixin = find(node.invisibleAnnotations, node.visibleAnnotations, MIXIN);
        if (mixin == null) return true;
        Work work = new Work(node, refmap);
        List<Object> types = new ArrayList<>();
        for (Object type : list(value(mixin, "value"))) {
            if (target(work, ((Type) type).getInternalName())) types.add(type);
        }
        List<Object> written = new ArrayList<>();
        for (Object text : list(value(mixin, "targets"))) {
            if (target(work, written(work, text))) {
                written.add(work.to.get(work.to.size() - 1).replace('/', '.'));
            }
        }
        set(mixin, "value", types.isEmpty() ? null : types);
        set(mixin, "targets", written.isEmpty() ? null : written);
        boolean plainAccess = isAllAccessors(node);
        if (work.from.isEmpty()) {
            notes.add(Notes.Kind.MIXIN, name);
            if (plainAccess) {
                // Other code may still name the interface, so it lives on without a class that has it.
                stripMixin(node);
                for (MethodNode method : node.methods) body(work, method, null);
                put(node);
            } else {
                result.classes.remove(name);
            }
            return false;
        }
        String only = work.from.size() == 1 && host.get(work.to.get(0)) != null ? work.from.get(0) : null;
        if (plainAccess && only != null) {
            duck(work, mixin, only);
            return true;
        }
        if (only != null) shadows(work, only);
        Set<String> filled = filled(node);
        for (Iterator<MethodNode> it = node.methods.iterator(); it.hasNext(); ) {
            MethodNode method = it.next();
            why = "";
            if (only != null && isAccessor(method)) {
                body(work, method, only);
            } else if (isAccessor(method)) {
                nameAccessor(work, method);
            } else if (has(method, OVERWRITE)) {
                if (needsLost(node, method)) {
                    work.drop(method.name + method.desc);
                    it.remove();
                } else if (!overwrite(work, method)) {
                    it.remove();
                }
            }
        }
        for (MethodNode method : new ArrayList<>(node.methods)) {
            if (unwanted.contains("both " + node.name + "." + method.name)) both(node, method);
            places(node, method);
        }
        List<MethodNode> added = new ArrayList<>();
        for (Iterator<MethodNode> it = node.methods.iterator(); it.hasNext(); ) {
            MethodNode method = it.next();
            AnnotationNode injector = injector(method);
            why = "";
            if (injector != null && (needsLost(node, method) && because("it needs something that is gone")
                    || !interfaces && (node.access & ACC_INTERFACE) != 0 && because("this Mixin takes no handlers in interfaces")
                    || !takesPlace(injector) && !canWrap(work, injector) && because("this Mixin takes no such place in a constructor")
                    || !inject(work, method, injector, added)
                    || !takesPlace(injector) && !wrap(work, method, injector, added) && because("the call in the constructor cannot be wrapped"))) {
                work.drop(method.name + method.desc);
                it.remove();
                if (unwanted.contains("whole " + name)) {
                    result.classes.remove(name);
                    return false;
                }
            }
        }
        node.methods.addAll(added);
        if (dropped(work, filled) && unwanted.contains("whole " + name)) {
            result.classes.remove(name);
            return false;
        }
        startValues(work);
        if (only == null) nameShadows(work);
        put(node);
        return true;
    }

    /** Takes out the parts that read what was only filled in by parts that are gone. */
    private boolean dropped(Work work, Set<String> filled) {
        boolean any = false;
        for (boolean again = true; again; ) {
            again = false;
            Set<String> empty = new HashSet<>(filled);
            empty.removeAll(filled(work.node));
            if (empty.isEmpty()) break;
            for (MethodNode method : new ArrayList<>(work.node.methods)) {
                if (injector(method) == null && !has(method, OVERWRITE)) continue;
                String field = read(work.node, method, empty);
                if (field == null) continue;
                because("what fills " + field + " does not fit");
                work.drop(method.name + method.desc);
                work.node.methods.remove(method);
                any = again = true;
            }
        }
        return any;
    }

    /** The mixin's own fields that get their content from what it adds to the game, and have no value from the start. */
    private static Set<String> filled(ClassNode node) {
        Set<String> fields = new HashSet<>();
        for (FieldNode field : node.fields) {
            if (!field.desc.equals("Z") && find(field.visibleAnnotations, field.invisibleAnnotations, SHADOW) == null) fields.add(field.name);
        }
        Set<MethodNode> used = new HashSet<>();
        for (MethodNode method : node.methods) {
            if ((method.access & ACC_PRIVATE) == 0 || injector(method) != null) reach(node, method, used);
        }
        Set<String> filled = new HashSet<>();
        Set<String> start = new HashSet<>();
        for (MethodNode method : node.methods) {
            if (!method.name.startsWith("<") && !used.contains(method)) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn.getOpcode() != PUTFIELD && insn.getOpcode() != PUTSTATIC || !((FieldInsnNode) insn).owner.equals(node.name)) continue;
                if (method.name.startsWith("<")) start.add(((FieldInsnNode) insn).name);
                else if (insn.getPrevious() == null || insn.getPrevious().getOpcode() != ACONST_NULL) filled.add(((FieldInsnNode) insn).name);
            }
        }
        filled.retainAll(fields);
        filled.removeAll(start);
        return filled;
    }

    /** One of these fields that a method reads without asking whether there is anything in it. */
    private static String read(ClassNode node, MethodNode from, Set<String> fields) {
        Set<MethodNode> used = new HashSet<>();
        reach(node, from, used);
        for (MethodNode method : used) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn.getOpcode() != GETFIELD && insn.getOpcode() != GETSTATIC) continue;
                FieldInsnNode field = (FieldInsnNode) insn;
                AbstractInsnNode next = insn.getNext();
                boolean asked = next != null && (next.getOpcode() == IFNULL || next.getOpcode() == IFNONNULL);
                if (!asked && field.owner.equals(node.name) && fields.contains(field.name)) return field.name;
            }
        }
        return null;
    }

    /** A method and all others of its class that it leads to. */
    private static void reach(ClassNode node, MethodNode from, Set<MethodNode> used) {
        if (!used.add(from)) return;
        Set<String> called = new HashSet<>();
        for (AbstractInsnNode insn : from.instructions) {
            if (insn instanceof MethodInsnNode && ((MethodInsnNode) insn).owner.equals(node.name)) {
                called.add(((MethodInsnNode) insn).name + ((MethodInsnNode) insn).desc);
            } else if (insn instanceof InvokeDynamicInsnNode) {
                for (Object argument : ((InvokeDynamicInsnNode) insn).bsmArgs) {
                    if (argument instanceof Handle && ((Handle) argument).getOwner().equals(node.name)) called.add(((Handle) argument).getName() + ((Handle) argument).getDesc());
                }
            }
        }
        for (MethodNode method : node.methods) {
            if (called.contains(method.name + method.desc)) reach(node, method, used);
        }
    }

    /** Newer Mixins let one handler have several places where older ones take exactly one. Writes it the host's way, with a copy for each place. */
    private void places(ClassNode node, MethodNode handler) {
        AnnotationNode injector = injector(handler);
        ClassInfo kind = injector == null ? null : host.get(Type.getType(injector.desc).getInternalName());
        Object places = injector == null ? null : value(injector, "at");
        if (kind == null || !(places instanceof List) || !takesOne(kind, "at")) return;
        List<?> all = (List<?>) places;
        for (int i = all.size() - 1; i >= 0; i--) {
            MethodNode copy = handler;
            if (i > 0) {
                copy = new MethodNode(handler.access, Unique.prefix(modId, node.name) + handler.name + "$" + i, handler.desc, handler.signature, handler.exceptions.toArray(new String[0]));
                handler.accept(copy);
                node.methods.add(copy);
            }
            AnnotationNode own = injector(copy);
            AnnotationNode place = (AnnotationNode) list(value(own, "at")).get(i);
            set(own, "at", place);
            if (!takesOne(kind, "slice")) continue;
            // With one place there is one part of the method to look in, and it needs no name.
            Object wanted = value(place, "slice");
            AnnotationNode part = null;
            for (Object slice : list(value(own, "slice"))) {
                Object id = value((AnnotationNode) slice, "id");
                if ((id == null ? "" : id).equals(wanted == null ? "" : wanted)) part = (AnnotationNode) slice;
            }
            if (part != null) set(part, "id", null);
            set(place, "slice", null);
            set(own, "slice", part);
        }
    }

    private static boolean takesOne(ClassInfo annotation, String key) {
        List<MemberInfo> known = annotation.methodsNamed(key);
        return known.size() == 1 && !known.get(0).desc.startsWith("()[");
    }

    /** Has a handler that gives another list add to the one it is given instead. */
    private void both(ClassNode node, MethodNode handler) {
        String list = "Ljava/util/List;";
        if (!handler.desc.equals("(" + list + ")" + list)) return;
        boolean isStatic = (handler.access & ACC_STATIC) != 0;
        MethodNode front = new MethodNode(handler.access, handler.name, handler.desc, null, null);
        front.visibleAnnotations = handler.visibleAnnotations;
        front.invisibleAnnotations = handler.invisibleAnnotations;
        handler.visibleAnnotations = null;
        handler.invisibleAnnotations = null;
        handler.name = Unique.prefix(modId, node.name) + handler.name;
        int local = isStatic ? 0 : 1;
        front.visitCode();
        front.visitVarInsn(ALOAD, local);
        if (!isStatic) front.visitVarInsn(ALOAD, 0);
        front.visitVarInsn(ALOAD, local);
        front.visitMethodInsn(isStatic ? INVOKESTATIC : INVOKESPECIAL, node.name, handler.name, handler.desc, (node.access & ACC_INTERFACE) != 0);
        front.visitMethodInsn(INVOKESTATIC, shapes.helper(), "both", "(" + list + list + ")" + list, false);
        front.visitInsn(ARETURN);
        front.visitMaxs(0, 0);
        node.methods.add(front);
    }

    /** Whether the Mixin of this host accepts a handler in such a place. It would turn the whole mixin down otherwise. */
    private boolean takesPlace(AnnotationNode injector) {
        if (constructors || !injector.desc.equals(INJECT)) return true;
        boolean constructor = false;
        for (Object text : list(value(injector, "method"))) constructor |= text.toString().contains("<init>");
        if (!constructor) return true;
        for (Object at : list(value(injector, "at"))) {
            if (!String.valueOf(value((AnnotationNode) at, "value")).matches("RETURN|TAIL")) return false;
        }
        return true;
    }

    /** Whether a place in a constructor is one that can be reached by wrapping what happens there. */
    private boolean canWrap(Work work, AnnotationNode injector) {
        List<?> ats = list(value(injector, "at"));
        if (ats.size() != 1 || work.to.size() != 1 || Boolean.TRUE.equals(value(injector, "cancellable")) || host.get(OPERATION) == null) return false;
        AnnotationNode at = (AnnotationNode) ats.get(0);
        return String.valueOf(value(at, "value")).matches("INVOKE|INVOKE_ASSIGN|FIELD") && value(at, "by") == null;
    }

    /** Makes a handler for a place in a constructor one that is given the call there, makes it, and calls the original handler before or after. */
    private boolean wrap(Work work, MethodNode handler, AnnotationNode injector, List<MethodNode> added) {
        MethodNode marked = injector(handler) == injector ? handler : added.isEmpty() ? null : added.get(added.size() - 1);
        Selector constructor = Selector.parse(list(value(injector, "method")).get(0).toString());
        ClassInfo target = host.get(work.to.get(0));
        if (marked == null || injector(marked) != injector || constructor == null || target == null) return false;
        List<MemberInfo> all = target.methodsNamed("<init>");
        MemberInfo method = constructor.desc != null ? target.methods.get("<init>" + constructor.desc) : all.size() == 1 ? all.get(0) : null;
        AnnotationNode at = (AnnotationNode) list(value(injector, "at")).get(0);
        AbstractInsnNode step = method == null ? null : callAt(code(method), at);
        if (step == null || step instanceof MethodInsnNode && ((MethodInsnNode) step).name.equals("<init>")) return false;
        boolean after = shift(at).equals("AFTER") || "INVOKE_ASSIGN".equals(value(at, "value"));

        Type[] takes = Type.getArgumentTypes(marked.desc);
        int callback = Locals.callback(takes);
        List<Type> now = new ArrayList<>(Arrays.asList(Places.takes(step)));
        int operation = now.size();
        now.add(Type.getObjectType(OPERATION));
        int[] where = new int[takes.length];
        for (int i = 0; i < takes.length; i++) {
            where[i] = now.size();
            if (i != callback) now.add(takes[i]);
        }
        Type gives = Places.gives(step);
        MethodNode front = new MethodNode(marked.access & ~(ACC_PUBLIC | ACC_PROTECTED) | ACC_PRIVATE, marked.name, Type.getMethodDescriptor(gives, now.toArray(new Type[0])), null, null);
        int[] local = new int[now.size() + 1];
        local[0] = 1;
        for (int i = 0; i < now.size(); i++) local[i + 1] = local[i] + now.get(i).getSize();
        marked.name = Unique.prefix(modId, work.node.name) + marked.name;
        String info = takes[callback].getInternalName();
        Runnable call = () -> {
            front.visitVarInsn(ALOAD, 0);
            for (int i = 0; i < takes.length; i++) {
                if (i != callback) {
                    front.visitVarInsn(takes[i].getOpcode(ILOAD), local[where[i]]);
                    continue;
                }
                front.visitTypeInsn(NEW, info);
                front.visitInsn(DUP);
                front.visitLdcInsn("<init>");
                front.visitInsn(ICONST_0);
                front.visitMethodInsn(INVOKESPECIAL, info, "<init>", "(Ljava/lang/String;Z)V", false);
            }
            front.visitMethodInsn(INVOKESPECIAL, work.node.name, marked.name, marked.desc, false);
        };
        front.visitCode();
        if (!after) call.run();
        front.visitVarInsn(ALOAD, local[operation]);
        Shapes.pack(front, now.subList(0, operation).toArray(new Type[0]), 1);
        front.visitMethodInsn(INVOKEINTERFACE, OPERATION, "call", "([Ljava/lang/Object;)Ljava/lang/Object;", true);
        if (gives.getSort() == Type.VOID) front.visitInsn(POP);
        else Shapes.unpack(front, gives);
        if (after && gives.getSort() != Type.VOID) front.visitVarInsn(gives.getOpcode(ISTORE), local[now.size()]);
        if (after) call.run();
        if (after && gives.getSort() != Type.VOID) front.visitVarInsn(gives.getOpcode(ILOAD), local[now.size()]);
        front.visitInsn(gives.getOpcode(IRETURN));
        front.visitMaxs(0, 0);

        AnnotationNode wrap = new AnnotationNode(OPERATION_WRAPPER);
        set(wrap, "method", value(injector, "method"));
        if ("INVOKE_ASSIGN".equals(value(at, "value"))) set(at, "value", "INVOKE");
        set(at, "shift", null);
        set(wrap, "at", new ArrayList<>(Collections.singletonList(at)));
        if (value(injector, "slice") != null) set(wrap, "slice", value(injector, "slice"));
        set(wrap, "require", 0);
        front.visibleAnnotations = new ArrayList<>(Collections.singletonList(wrap));
        front.visibleParameterAnnotations = moved(marked.visibleParameterAnnotations, where, callback, now.size());
        front.invisibleParameterAnnotations = moved(marked.invisibleParameterAnnotations, where, callback, now.size());
        marked.visibleParameterAnnotations = marked.invisibleParameterAnnotations = null;
        marked.visibleAnnotableParameterCount = marked.invisibleAnnotableParameterCount = 0;
        for (List<AnnotationNode> annotations : Arrays.asList(marked.visibleAnnotations, marked.invisibleAnnotations)) {
            if (annotations != null) annotations.remove(injector);
        }
        added.add(front);
        return true;
    }

    /** What comes after a call and after its result has been put into a variable. */
    private static AbstractInsnNode behindAssignment(AbstractInsnNode call) {
        AbstractInsnNode next = call.getNext();
        while (next != null && (next.getOpcode() < 0 || next.getOpcode() == CHECKCAST) && next.getNext() != null) next = next.getNext();
        return next != null && next.getOpcode() >= ISTORE && next.getOpcode() <= ASTORE && next.getNext() != null ? next.getNext() : call.getNext();
    }

    /** The call or field a place is about, whether it is before or after it. */
    private AbstractInsnNode callAt(MethodNode code, AnnotationNode at) {
        AnnotationNode there = new AnnotationNode(at.desc);
        for (String key : new String[] {"value", "target", "ordinal"}) {
            Object value = value(at, key);
            if (value != null) set(there, key, value.equals("INVOKE_ASSIGN") ? "INVOKE" : value);
        }
        List<AbstractInsnNode> places = placesIn(code, there, null);
        return places.isEmpty() ? null : places.get(0);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<AnnotationNode>[] moved(List<AnnotationNode>[] marks, int[] where, int without, int size) {
        if (marks == null) return null;
        List<AnnotationNode>[] now = new List[size];
        for (int i = 0; i < where.length && i < marks.length; i++) {
            if (i != without) now[where[i]] = marks[i];
        }
        return now;
    }

    /** The instructions a place means. None when that cannot be told. */
    private List<AbstractInsnNode> placesIn(MethodNode code, AnnotationNode at, Work old) {
        List<AbstractInsnNode> places = new ArrayList<>();
        String kind = String.valueOf(value(at, "value"));
        Object ordinal = value(at, "ordinal");
        if (code == null || code.instructions.size() == 0) return places;
        if (kind.equals("HEAD")) {
            places.add(code.instructions.getFirst());
            return places;
        }
        if (kind.equals("RETURN") || kind.equals("TAIL")) {
            for (AbstractInsnNode insn : code.instructions) {
                if (insn.getOpcode() >= IRETURN && insn.getOpcode() <= RETURN) places.add(insn);
            }
            if (kind.equals("TAIL") && places.size() > 1) places = places.subList(places.size() - 1, places.size());
        } else if (kind.matches("INVOKE|INVOKE_ASSIGN|FIELD") && value(at, "target") != null) {
            String text = value(at, "target").toString();
            Selector wanted = Selector.parse(old == null ? text : old.known(text));
            if (wanted == null) return places;
            for (Places.Step step : Places.steps(code, null)) {
                boolean field = step.insn instanceof FieldInsnNode;
                String owner = field ? ((FieldInsnNode) step.insn).owner : ((MethodInsnNode) step.insn).owner;
                String name = field ? ((FieldInsnNode) step.insn).name : ((MethodInsnNode) step.insn).name;
                String desc = field ? ((FieldInsnNode) step.insn).desc : ((MethodInsnNode) step.insn).desc;
                if (field != kind.equals("FIELD") || !name.equals(wanted.name) || wanted.owner != null && !owner.equals(wanted.owner) || wanted.desc != null && !desc.equals(wanted.desc)) continue;
                int by = shift(at).equals("AFTER") ? 1 : shift(at).equals("BY") && value(at, "by") instanceof Integer ? (Integer) value(at, "by") : 0;
                int place = code.instructions.indexOf(step.insn) + by;
                if (kind.equals("INVOKE_ASSIGN")) places.add(behindAssignment(step.insn));
                else if (place >= 0 && place < code.instructions.size()) places.add(code.instructions.get(place));
            }
        }
        if (!(ordinal instanceof Integer) || (Integer) ordinal < 0) return places;
        return (Integer) ordinal < places.size() ? places.subList((Integer) ordinal, (Integer) ordinal + 1) : new ArrayList<>();
    }

    private boolean target(Work work, String name) {
        String there = names.cls(name);
        if (there == null || host.isFixed(there)) return false;
        work.from.add(name);
        work.to.add(there);
        return true;
    }

    private void put(ClassNode node) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        result.classes.put(node.name, writer.toByteArray());
    }

    /**
     * Mixin puts the start values of a mixin's fields right behind the call to the parent's constructor. When a
     * constructor makes more objects of its own class, which happens in classes that Forge and NeoForge changed,
     * it picks the wrong place. Setting them at the end is the next best thing.
     */
    private void startValues(Work work) {
        ClassNode node = work.node;
        MethodNode init = null;
        for (MethodNode method : node.methods) {
            if (method.name.equals("<init>")) init = method;
        }
        if (init == null || work.to.size() != 1) return;
        ClassNode target = targetNode(work.to.get(0));
        if (target == null) return;
        List<String> constructors = new ArrayList<>();
        boolean confusing = false;
        for (MethodNode method : target.methods) {
            if (!method.name.equals("<init>")) continue;
            boolean toParent = false;
            boolean own = false;
            for (AbstractInsnNode insn : method.instructions) {
                own |= insn.getOpcode() == NEW && ((TypeInsnNode) insn).desc.equals(target.name);
                toParent |= insn.getOpcode() == INVOKESPECIAL && ((MethodInsnNode) insn).name.equals("<init>") && ((MethodInsnNode) insn).owner.equals(target.superName);
            }
            if (toParent) constructors.add("<init>" + method.desc);
            confusing |= toParent && own;
        }
        AbstractInsnNode start = init.instructions.getFirst();
        while (start != null && start.getOpcode() != INVOKESPECIAL) start = start.getNext();
        if (!confusing || start == null) return;
        MethodNode handler = new MethodNode(ACC_PRIVATE, Unique.prefix(modId, node.name) + "start", "(L" + CALLBACK + ";)V", null, null);
        boolean any = false;
        for (AbstractInsnNode insn = start.getNext(); insn != null; ) {
            AbstractInsnNode next = insn.getNext();
            init.instructions.remove(insn);
            handler.instructions.add(insn);
            if (insn instanceof VarInsnNode && ((VarInsnNode) insn).var > 0) ((VarInsnNode) insn).var++;
            any |= insn.getOpcode() == PUTFIELD;
            insn = next;
        }
        init.instructions.add(new InsnNode(RETURN));
        init.localVariables = null;
        if (!any) return;
        handler.tryCatchBlocks.addAll(init.tryCatchBlocks);
        init.tryCatchBlocks.clear();
        AnnotationNode at = new AnnotationNode(AT);
        set(at, "value", "RETURN");
        AnnotationNode inject = new AnnotationNode(INJECT);
        set(inject, "method", constructors);
        set(inject, "at", new ArrayList<>(Collections.singletonList(at)));
        handler.visibleAnnotations = new ArrayList<>(Collections.singletonList(inject));
        node.methods.add(0, handler);
    }

    // Annotations.

    private static AnnotationNode find(List<AnnotationNode> one, List<AnnotationNode> other, String desc) {
        for (List<AnnotationNode> annotations : Arrays.asList(one, other)) {
            if (annotations == null) continue;
            for (AnnotationNode annotation : annotations) {
                if (annotation.desc.equals(desc)) return annotation;
            }
        }
        return null;
    }

    private static boolean has(MethodNode method, String desc) {
        return find(method.visibleAnnotations, method.invisibleAnnotations, desc) != null;
    }

    private static void remove(MethodNode method, String desc) {
        if (method.visibleAnnotations != null) method.visibleAnnotations.removeIf(a -> a.desc.equals(desc));
        if (method.invisibleAnnotations != null) method.invisibleAnnotations.removeIf(a -> a.desc.equals(desc));
    }

    static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i < annotation.values.size(); i += 2) {
            if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
        }
        return null;
    }

    /** A null value takes the key out. */
    static void set(AnnotationNode annotation, String key, Object value) {
        if (annotation.values == null) annotation.values = new ArrayList<>();
        for (int i = 0; i < annotation.values.size(); i += 2) {
            if (!annotation.values.get(i).equals(key)) continue;
            if (value == null) {
                annotation.values.remove(i + 1);
                annotation.values.remove(i);
            } else {
                annotation.values.set(i + 1, value);
            }
            return;
        }
        if (value != null) {
            annotation.values.add(key);
            annotation.values.add(value);
        }
    }

    private static List<?> list(Object value) {
        return value instanceof List ? (List<?>) value : value == null ? Collections.emptyList() : Collections.singletonList(value);
    }

    /** The annotation that says where a method goes into the game. All of them have a list of methods. */
    private static AnnotationNode injector(MethodNode method) {
        for (List<AnnotationNode> annotations : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (annotations == null) continue;
            for (AnnotationNode annotation : annotations) {
                if (value(annotation, "method") != null && !annotation.desc.endsWith("/Definition;")) return annotation;
            }
        }
        return null;
    }

    // Reaching into a class: accessors and shadows.

    private static boolean isAccessor(MethodNode method) {
        return has(method, ACCESSOR) || has(method, INVOKER);
    }

    private static boolean isAllAccessors(ClassNode node) {
        if ((node.access & ACC_INTERFACE) == 0 || node.methods.isEmpty()) return false;
        for (MethodNode method : node.methods) {
            if (!isAccessor(method)) return false;
        }
        return true;
    }

    private static void stripMixin(ClassNode node) {
        if (node.visibleAnnotations != null) node.visibleAnnotations.removeIf(a -> a.desc.equals(MIXIN));
        if (node.invisibleAnnotations != null) node.invisibleAnnotations.removeIf(a -> a.desc.equals(MIXIN));
    }

    /** An interface of accessors becomes a plain one that does the work itself, and a mixin that gives it to the class. */
    private void duck(Work work, AnnotationNode mixin, String target) {
        ClassNode plain = work.node;
        String name = plain.name;
        stripMixin(plain);
        for (MethodNode method : plain.methods) body(work, method, target);
        plain.name = home + name;
        plain.access |= ACC_PUBLIC;
        // Several mods may give one class the same thing under the same name, and Java would not know which of them is meant.
        for (MethodNode method : plain.methods) {
            if (!method.name.startsWith("<")) result.renamed.put(plain.name + "." + method.name + method.desc, Unique.prefix(modId, name) + method.name);
        }
        plain.innerClasses.clear();
        plain.outerClass = null;
        plain.nestHostClass = null;
        plain.nestMembers = null;
        replaced.put(name, plain.name);
        put(plain);
        ClassNode giver = new ClassNode();
        boolean itf = host.get(work.to.get(0)).isInterface();
        giver.visit(plain.version, itf ? ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT : ACC_PUBLIC | ACC_ABSTRACT | ACC_SUPER, name, null,
                "java/lang/Object", new String[] {plain.name});
        giver.invisibleAnnotations = new ArrayList<>(Collections.singletonList(mixin));
        put(giver);
    }

    private void followReplaced() {
        SimpleRemapper remapper = new SimpleRemapper(ASM9, replaced);
        for (Map.Entry<String, byte[]> entry : result.classes.entrySet()) {
            if (replaced.containsKey(entry.getKey())) continue;
            ClassWriter writer = new ClassWriter(0);
            new ClassReader(entry.getValue()).accept(new ClassRemapper(writer, remapper), 0);
            entry.setValue(writer.toByteArray());
        }
    }

    /** What an accessor is for, from its annotation or else from its own name. */
    private static String accessed(Work work, MethodNode method, AnnotationNode annotation) {
        Object said = value(annotation, "value");
        String text = said == null ? "" : said.toString();
        if (text.isEmpty()) {
            text = method.name.replaceFirst("^(?:get|set|is|call|invoke|new|create)(?=[A-Z_$])", "");
            boolean constant = text.equals(text.toUpperCase(java.util.Locale.ROOT)) && text.length() > 1;
            if (!constant && !text.isEmpty()) text = Character.toLowerCase(text.charAt(0)) + text.substring(1);
        }
        Selector selector = Selector.parse(work.known(text));
        return selector == null ? text : selector.name;
    }

    /** Gives an accessor a body of its own. Without a target it does nothing. */
    private void body(Work work, MethodNode method, String target) {
        AnnotationNode invoker = find(method.visibleAnnotations, method.invisibleAnnotations, INVOKER);
        AnnotationNode accessor = find(method.visibleAnnotations, method.invisibleAnnotations, ACCESSOR);
        String wanted = accessed(work, method, invoker != null ? invoker : accessor);
        remove(method, INVOKER);
        remove(method, ACCESSOR);
        remove(method, "Lorg/spongepowered/asm/mixin/Mutable;");
        remove(method, "Lorg/spongepowered/asm/mixin/Final;");
        boolean isStatic = (method.access & ACC_STATIC) != 0;
        method.access &= ~ACC_ABSTRACT;
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        method.localVariables = null;
        Type result = Type.getReturnType(method.desc);
        Type[] arguments = Type.getArgumentTypes(method.desc);
        method.visitCode();
        if (target == null) {
            Shapes.empty(method, result);
        } else if (invoker != null && (wanted.equals("<init>") || isStatic && !method.desc.endsWith("V") && result.getSort() == Type.OBJECT
                && result.getInternalName().equals(target) && wanted.equals(lowerFirst(shortName(target))))) {
            method.visitTypeInsn(NEW, target);
            method.visitInsn(DUP);
            load(method, arguments, 0);
            method.visitMethodInsn(INVOKESPECIAL, target, "<init>", Type.getMethodDescriptor(Type.VOID_TYPE, arguments), false);
        } else {
            if (!isStatic) {
                method.visitVarInsn(ALOAD, 0);
                method.visitTypeInsn(CHECKCAST, target);
            }
            if (invoker != null) {
                load(method, arguments, isStatic ? 0 : 1);
                boolean itf = isInterface(target);
                method.visitMethodInsn(isStatic ? INVOKESTATIC : itf ? INVOKEINTERFACE : INVOKEVIRTUAL, target, wanted, method.desc, itf);
            } else if (arguments.length == 0) {
                method.visitFieldInsn(isStatic ? GETSTATIC : GETFIELD, target, wanted, result.getDescriptor());
            } else {
                load(method, arguments, isStatic ? 0 : 1);
                method.visitFieldInsn(isStatic ? PUTSTATIC : PUTFIELD, target, wanted, arguments[0].getDescriptor());
            }
        }
        method.visitInsn(result.getOpcode(IRETURN));
        method.visitMaxs(0, 0);
    }

    private static String shortName(String name) {
        return name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('$')) + 1);
    }

    private static String lowerFirst(String text) {
        return text.isEmpty() ? text : Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }

    private static void load(MethodNode method, Type[] arguments, int local) {
        for (Type argument : arguments) {
            method.visitVarInsn(argument.getOpcode(ILOAD), local);
            local += argument.getSize();
        }
    }

    private boolean isInterface(String target) {
        ClassInfo info = source == null ? null : source.get(target);
        if (info == null) info = host.get(names.cls(target));
        return info != null && info.isInterface();
    }

    /** With several targets an accessor has to stay one, under the new name of what it reaches for. */
    private void nameAccessor(Work work, MethodNode method) {
        AnnotationNode annotation = find(method.visibleAnnotations, method.invisibleAnnotations, INVOKER);
        boolean field = annotation == null;
        if (field) annotation = find(method.visibleAnnotations, method.invisibleAnnotations, ACCESSOR);
        String wanted = accessed(work, method, annotation);
        Type[] arguments = Type.getArgumentTypes(method.desc);
        Target there = field ? names.field(work.from.get(0), wanted, (arguments.length == 0 ? Type.getReturnType(method.desc) : arguments[0]).getDescriptor())
                : names.method(work.from.get(0), wanted, method.desc);
        set(annotation, "value", there == null ? wanted : there.name);
    }

    /** Shadows stand for members of the class being changed. Code that uses them goes to the member itself from now on. */
    private void shadows(Work work, String target) {
        ClassNode node = work.node;
        Set<String> fields = new HashSet<>();
        Map<String, String> methods = new HashMap<>();
        Map<String, Boolean> statics = new HashMap<>();
        for (Iterator<FieldNode> it = node.fields.iterator(); it.hasNext(); ) {
            FieldNode field = it.next();
            if (find(field.visibleAnnotations, field.invisibleAnnotations, SHADOW) == null) continue;
            fields.add(field.name);
            it.remove();
        }
        for (Iterator<MethodNode> it = node.methods.iterator(); it.hasNext(); ) {
            MethodNode method = it.next();
            AnnotationNode shadow = find(method.visibleAnnotations, method.invisibleAnnotations, SHADOW);
            if (shadow == null) continue;
            Object prefix = value(shadow, "prefix");
            methods.put(method.name + method.desc, withoutPrefix(method.name, prefix));
            statics.put(method.name + method.desc, (method.access & ACC_STATIC) != 0);
            it.remove();
        }
        inherited(node, fields, methods, statics);
        if (fields.isEmpty() && methods.isEmpty()) return;
        Map<String, MethodNode> bridges = new LinkedHashMap<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof FieldInsnNode) {
                    FieldInsnNode access = (FieldInsnNode) insn;
                    if (!access.owner.equals(node.name) || !fields.contains(access.name)) continue;
                    access.owner = target;
                    access.name = withoutPrefix(access.name, null);
                    if (access.getOpcode() == GETFIELD) {
                        method.instructions.insertBefore(insn, new TypeInsnNode(CHECKCAST, target));
                    } else if (access.getOpcode() == PUTFIELD) {
                        boolean wide = Type.getType(access.desc).getSize() == 2;
                        for (int opcode : wide ? new int[] {DUP2_X1, POP2, CHECKCAST, DUP_X2, POP} : new int[] {SWAP, CHECKCAST, SWAP}) {
                            method.instructions.insertBefore(insn, opcode == CHECKCAST ? new TypeInsnNode(CHECKCAST, target) : new InsnNode(opcode));
                        }
                    }
                } else if (insn instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) insn;
                    String key = call.name + call.desc;
                    if (!call.owner.equals(node.name) || !methods.containsKey(key)) continue;
                    if (statics.get(key)) {
                        call.owner = target;
                        call.name = methods.get(key);
                        call.itf = isInterface(target);
                    } else {
                        MethodNode bridge = bridges.computeIfAbsent(key, k -> bridge(node, target, methods.get(k), k.substring(k.indexOf('('))));
                        call.setOpcode(INVOKESTATIC);
                        call.name = bridge.name;
                        call.desc = bridge.desc;
                        call.itf = (node.access & ACC_INTERFACE) != 0;
                    }
                } else if (insn instanceof InvokeDynamicInsnNode) {
                    Object[] arguments = ((InvokeDynamicInsnNode) insn).bsmArgs;
                    for (int i = 0; i < arguments.length; i++) {
                        if (!(arguments[i] instanceof Handle)) continue;
                        Handle handle = (Handle) arguments[i];
                        String key = handle.getName() + handle.getDesc();
                        if (!handle.getOwner().equals(node.name) || !methods.containsKey(key)) continue;
                        if (statics.get(key)) {
                            arguments[i] = new Handle(H_INVOKESTATIC, target, methods.get(key), handle.getDesc(), isInterface(target));
                        } else {
                            boolean itf = isInterface(target);
                            arguments[i] = new Handle(itf ? H_INVOKEINTERFACE : H_INVOKEVIRTUAL, target, methods.get(key), handle.getDesc(), itf);
                        }
                    }
                }
            }
        }
        node.methods.addAll(bridges.values());
    }

    private static String withoutPrefix(String name, Object prefix) {
        String p = prefix == null ? "shadow$" : prefix.toString();
        return !p.isEmpty() && name.startsWith(p) ? name.substring(p.length()) : name;
    }

    /** Takes a plain object, because the mixin's own type is gone once it is part of the game, and not every Mixin replaces it here. */
    private MethodNode bridge(ClassNode node, String target, String name, String desc) {
        MethodNode bridge = new MethodNode(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, Unique.prefix(modId, node.name) + "shadow$" + name.replaceAll("[<>]", "_"),
                "(Ljava/lang/Object;" + desc.substring(1), null, null);
        bridge.visitCode();
        bridge.visitVarInsn(ALOAD, 0);
        bridge.visitTypeInsn(CHECKCAST, target);
        load(bridge, Type.getArgumentTypes(desc), 1);
        boolean itf = isInterface(target);
        bridge.visitMethodInsn(itf ? INVOKEINTERFACE : INVOKEVIRTUAL, target, name, desc, itf);
        bridge.visitInsn(Type.getReturnType(desc).getOpcode(IRETURN));
        bridge.visitMaxs(0, 0);
        return bridge;
    }

    /** With several targets shadows have to stay, and take the new name of what they stand for. */
    /** A mixin may come from another one, whose shadows are its own as well. */
    private void inherited(ClassNode node, Set<String> fields, Map<String, String> methods, Map<String, Boolean> statics) {
        Set<String> ownFields = new HashSet<>();
        Set<String> ownMethods = new HashSet<>();
        for (FieldNode field : node.fields) ownFields.add(field.name);
        for (MethodNode method : node.methods) ownMethods.add(method.name + method.desc);
        byte[] content = node.superName == null ? null : originals.get(node.superName);
        for (int depth = 0; content != null && depth < 20; depth++) {
            ClassNode parent = new ClassNode();
            new ClassReader(content).accept(parent, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            for (FieldNode field : parent.fields) {
                boolean shadow = find(field.visibleAnnotations, field.invisibleAnnotations, SHADOW) != null;
                if (ownFields.add(field.name) && shadow) fields.add(field.name);
            }
            for (MethodNode method : parent.methods) {
                AnnotationNode shadow = find(method.visibleAnnotations, method.invisibleAnnotations, SHADOW);
                String key = method.name + method.desc;
                if (!ownMethods.add(key) || shadow == null || methods.containsKey(key)) continue;
                methods.put(key, withoutPrefix(method.name, value(shadow, "prefix")));
                statics.put(key, (method.access & ACC_STATIC) != 0);
            }
            content = originals.get(parent.superName);
        }
    }

    private void nameShadows(Work work) {
        for (MethodNode method : work.node.methods) {
            if (!has(method, SHADOW)) continue;
            Target there = names.method(work.from.get(0), withoutPrefix(method.name, null), method.desc);
            if (there != null) result.renamed.put(work.node.name + "." + method.name + method.desc, there.name);
        }
        for (FieldNode field : work.node.fields) {
            if (find(field.visibleAnnotations, field.invisibleAnnotations, SHADOW) == null) continue;
            Target there = names.field(work.from.get(0), field.name, field.desc);
            if (there != null) result.renamed.put(work.node.name + "." + field.name, there.name);
        }
    }

    private boolean overwrite(Work work, MethodNode method) {
        for (int i = 0; i < work.from.size(); i++) {
            Target there = names.method(work.from.get(i), method.name, method.desc);
            ClassInfo target = host.get(work.to.get(i));
            MemberInfo now = there == null || target == null ? null : target.methods.get(there.name + names.desc(method.desc));
            if (there == null || target != null && now == null) continue;
            if (otherGame && now != null) {
                double same = alike(oldCode(new Target(work.from.get(i), method.name, method.desc)), code(now));
                if (same < STILL_THE_SAME && because("the game's own has changed, only " + Math.round(100 * same) + "% is as before")) continue;
            }
            result.renamed.put(work.node.name + "." + method.name + method.desc, there.name);
            return true;
        }
        work.drop(method.name + method.desc);
        return false;
    }

    /** How much of what a method of the game did it still does. What loaders added to it does not count. */
    private double alike(MethodNode old, MethodNode now) {
        if (old == null || now == null) return 1;
        List<Places.Step> before = Places.steps(old, names);
        List<Places.Step> after = Places.steps(now, null);
        before.removeIf(step -> isLoaders(step.insn));
        after.removeIf(step -> isLoaders(step.insn));
        return Places.alike(before, after);
    }

    // Injections.

    /** A method of the game that a handler goes into, after translation. */
    private static final class Spot {
        final String text;
        /** The method itself, or null when it could not be looked at. */
        final MemberInfo method;
        /** What the mod thinks the method takes, in new names. Null when it did not say and could not be found. */
        final String expected;
        /** The same method in the game the mod was made for, in that game's names. Null when that is not known. */
        final Target old;
        /** The call inside it that the handler is about, if any. */
        CallHandlers.Call call;
        /** Whether there are several such calls that are not alike. */
        boolean mixed;

        Spot(String text, MemberInfo method, String expected) {
            this(text, method, expected, null);
        }

        Spot(String text, MemberInfo method, String expected, Target old) {
            this.text = text;
            this.method = method;
            this.expected = expected;
            this.old = old;
        }

        boolean changed() {
            return method != null && expected != null && !method.desc.equals(expected) || mixed || call != null && !call.before.equals(call.now);
        }

        void sees(CallHandlers.Call found) {
            if (call == null) call = found;
            else mixed |= !call.sameShape(found);
        }

        boolean sameShape(Spot other) {
            if (mixed || other.mixed) return false;
            boolean around = method == null || expected == null ? other.method == null || other.expected == null
                    : other.method != null && method.desc.equals(other.method.desc) && expected.equals(other.expected);
            return around && (call == null ? other.call == null : call.sameShape(other.call));
        }
    }

    private boolean inject(Work work, MethodNode handler, AnnotationNode injector, List<MethodNode> added) {
        int before = added.size();
        if (place(work, handler, injector, added)) return true;
        while (added.size() > before) added.remove(added.size() - 1);
        return false;
    }

    private boolean place(Work work, MethodNode handler, AnnotationNode injector, List<MethodNode> added) {
        List<Spot> spots = new ArrayList<>();
        for (Object text : list(value(injector, "method"))) spots(work, work.known(text.toString()), spots);
        if (spots.isEmpty()) because("no method " + list(value(injector, "method")));
        Object captures = value(injector, "locals");
        if (captures instanceof String[] && ((String[]) captures)[1].startsWith("CAPTURE_FAIL") && host.get(Locals.LOCAL) != null && Locals.callback(Type.getArgumentTypes(handler.desc)) > 0) {
            MethodNode front = Locals.askOneByOne(handler, work.node.name, (work.node.access & ACC_INTERFACE) != 0, Unique.prefix(modId, work.node.name) + "all$" + handler.name);
            if (front != null) {
                added.add(front);
                handler = front;
                set(injector, "locals", null);
            }
        }
        List<List<List<Type>>> known = new ArrayList<>();
        for (Spot spot : spots) known.add(variables(spot.old == null ? null : oldCode(spot.old), injector, work));
        for (java.util.ListIterator<Spot> it = spots.listIterator(); it.hasNext(); ) {
            Spot spot = it.next();
            if (points(work, injector, spot)) continue;
            because("no place in " + spot.text + " for " + placesOf(injector));
            if (replaced(work, injector, spot)) continue;
            Spot moved = injector.desc.equals(INJECT) ? moved(work, injector, spot) : null;
            if (moved != null && points(work, injector, moved)) it.set(moved);
            else it.remove();
        }
        if (spots.isEmpty()) return false;
        for (Spot spot : spots) {
            List<List<Type>> now = variables(spot.method == null ? null : code(spot.method), injector, null);
            for (int i = 0; i < now.size(); i++) {
                List<Type> was = i == 0 && known.size() == 1 && !known.get(0).isEmpty() ? known.get(0).get(0) : null;
                int arguments = Type.getArgumentTypes(spot.method.desc).length;
                int wereArguments = spot.expected == null ? arguments : Type.getArgumentTypes(spot.expected).length;
                String missing = Locals.find(handler, was, wereArguments, now.get(i), arguments, names::desc);
                if (missing != null) return !because("no variable " + missing + " in " + spot.text);
            }
        }
        List<String> texts = new ArrayList<>();
        Spot changed = null;
        for (Spot spot : spots) {
            if (!texts.contains(spot.text)) texts.add(spot.text);
            if (spot.changed()) changed = spot;
            adapted |= spot.changed();
        }
        set(injector, "method", texts);
        if (value(injector, "require") != null) set(injector, "require", 0);
        set(injector, "expect", null);
        set(injector, "allow", null);
        Object locals = value(injector, "locals");
        if (locals instanceof String[] && ((String[]) locals)[1].startsWith("CAPTURE_FAIL")) {
            set(injector, "locals", new String[] {((String[]) locals)[0], "CAPTURE_FAILSOFT"});
        }
        if (changed == null) return true;
        for (Spot spot : spots) {
            if (!spot.sameShape(changed)) return fit(work, handler, injector, null, added) || !because("the places have different shapes");
        }
        return fit(work, handler, injector, changed, added) || !because("other shape at " + changed.text);
    }

    /** The variables at each of a handler's places, in new names. Nothing where that cannot be told. */
    private List<List<Type>> variables(MethodNode code, AnnotationNode injector, Work old) {
        List<List<Type>> all = new ArrayList<>();
        List<?> ats = list(value(injector, "at"));
        if (code == null || ats.size() != 1) return all;
        for (AbstractInsnNode place : placesIn(code, (AnnotationNode) ats.get(0), old)) {
            List<Type> types = Places.variables(code, place);
            if (types == null) return new ArrayList<>();
            List<Type> now = new ArrayList<>();
            for (Type type : types) now.add(old == null ? type : Type.getType(names.desc(type.getDescriptor())));
            all.add(now);
        }
        return all;
    }

    private static String placesOf(AnnotationNode injector) {
        StringBuilder text = new StringBuilder();
        for (Object at : list(value(injector, "at"))) {
            Object target = value((AnnotationNode) at, "target");
            text.append(text.length() == 0 ? "" : ", ").append(value((AnnotationNode) at, "value")).append(target == null ? "" : " " + target);
        }
        return text.toString();
    }

    private void spots(Work work, String text, List<Spot> spots) {
        Selector selector = Selector.parse(text);
        if (selector == null) {
            spots.add(new Spot(text, null, null));
            return;
        }
        for (int i = 0; i < work.from.size(); i++) {
            String from = work.from.get(i);
            ClassInfo target = host.get(work.to.get(i));
            List<String> descs = new ArrayList<>();
            if (selector.desc != null) {
                descs.add(selector.desc);
            } else {
                ClassInfo old = source == null ? null : source.get(from);
                if (old != null) {
                    for (MemberInfo method : old.methodsNamed(selector.name)) descs.add(method.desc);
                }
                if (descs.isEmpty()) descs.add(null);
            }
            for (String desc : descs) {
                Spot spot = spot(from, target, selector, desc);
                if (spot != null) spots.add(spot);
            }
        }
    }

    private Spot spot(String from, ClassInfo target, Selector selector, String desc) {
        if (selector.name.startsWith("<")) {
            if (target == null || desc == null) return new Spot(Selector.write(null, selector.name, selector.amount, null, false), null, null);
            MemberInfo same = target.methods.get(selector.name + names.desc(desc));
            if (same == null) {
                List<MemberInfo> all = target.methodsNamed(selector.name);
                if (all.size() != 1) return null;
                same = all.get(0);
            }
            return new Spot(Selector.write(null, selector.name, selector.amount, same.desc, false), same, names.desc(desc));
        }
        Target there = names.method(from, selector.name, desc == null ? "()V" : desc);
        String expected = desc == null ? null : names.desc(desc);
        Target old = desc == null ? null : new Target(from, selector.name, desc);
        if (there == null) {
            MemberInfo renamed = target == null || desc == null ? null : lambda(target, selector.name, expected, old);
            return renamed == null ? null : new Spot(Selector.write(null, renamed.name, selector.amount, renamed.desc, false), renamed, expected, old);
        }
        if (target == null) return new Spot(Selector.write(null, there.name, selector.amount, selector.desc == null ? null : expected, false), null, expected);
        MemberInfo found = desc == null ? null : lambda(target, there.name, expected, old);
        if (found == null) found = expected == null ? null : target.methods.get(there.name + expected);
        if (found == null) found = target.methods.get(there.name + there.desc);
        if (found == null) found = closest(target.methodsNamed(there.name), expected);
        if (found == null) return null;
        if (old != null) found = larger(target, found, old);
        boolean brief = selector.desc == null && found.name.equals(there.name) && found.desc.equals(expected) && target.methodsNamed(there.name).size() == 1;
        return new Spot(Selector.write(null, found.name, selector.amount, brief ? null : found.desc, false), found, expected, old);
    }

    /**
     * Java numbers the lambdas of a class, and a loader that compiles the game anew gets other numbers. What one does tells which it is.
     *
     * @param old the same method in the game the mod was made for
     */
    private MemberInfo lambda(ClassInfo target, String name, String desc, Target old) {
        if (desc == null) return null;
        boolean named = LAMBDA.matcher(name).matches();
        MethodNode before = named || !target.methods.containsKey(name + desc) ? oldCode(old) : null;
        if (!named && (before == null || (before.access & ACC_SYNTHETIC) == 0)) return null;
        String stem = named ? name.substring(0, name.lastIndexOf('$') + 1) : "lambda$";
        List<MemberInfo> alike = lambdas(target, stem, desc, false);
        if (named && alike.size() == 1) return alike.get(0);
        // The method around it may have another name as well, and the order in which it uses things decides that of its arguments.
        if (alike.isEmpty()) alike = lambdas(target, stem, desc, true);
        if (alike.isEmpty()) alike = lambdas(target, "lambda$", desc, false);
        if (alike.isEmpty()) alike = lambdas(target, "lambda$", desc, true);
        // The only one that takes and gives such things of the game is the right one, whatever it does now.
        if (alike.size() == 1 && desc.contains("Lnet/minecraft/")) return alike.get(0);
        if (before == null) return null;
        List<Places.Step> steps = Places.steps(before, names);
        MemberInfo best = null;
        double most = named && alike.size() > 0 && alike.get(0).name.startsWith(stem) ? -1 : 0.4; // without a name to go by, it has to look the part
        for (MemberInfo method : alike) {
            MethodNode code = code(method);
            if (code == null) continue;
            double score = Places.alike(steps, Places.steps(code, null)) + (method.name.equals(name) ? 0.01 : 0);
            if (score <= most) continue;
            most = score;
            best = method;
        }
        return best;
    }

    private static List<MemberInfo> lambdas(ClassInfo target, String stem, String desc, boolean anyOrder) {
        List<MemberInfo> all = new ArrayList<>();
        for (MemberInfo method : target.methods.values()) {
            if (!method.name.startsWith(stem) || !LAMBDA.matcher(method.name).matches()) continue;
            if (anyOrder ? sorted(method.desc).equals(sorted(desc)) : method.desc.equals(desc)) all.add(method);
        }
        return all;
    }

    private static String sorted(String desc) {
        String[] takes = Arrays.stream(Type.getArgumentTypes(desc)).map(Type::getDescriptor).sorted().toArray(String[]::new);
        return Arrays.toString(takes) + Type.getReturnType(desc);
    }

    /** A loader may give a method more to take, and leave one of the old shape that only calls it. What a mod is after is in the larger one then. */
    private MemberInfo larger(ClassInfo target, MemberInfo method, Target old) {
        MethodNode code = code(method);
        List<Places.Step> steps = code == null ? null : Places.steps(code, null);
        if (steps == null || steps.isEmpty() || steps.size() > 3) return method;
        for (Places.Step step : steps) {
            if (!(step.insn instanceof MethodInsnNode)) continue;
            MethodInsnNode call = (MethodInsnNode) step.insn;
            MemberInfo there = target.methods.get(call.name + call.desc);
            if (!call.owner.equals(target.name) || !call.name.equals(method.name) || there == null || there == method || there.isStatic() != method.isStatic()) continue;
            Type[] takes = Type.getArgumentTypes(method.desc);
            Type[] more = Type.getArgumentTypes(call.desc);
            if (more.length <= takes.length || !Type.getReturnType(call.desc).equals(Type.getReturnType(method.desc))) continue;
            int next = 0;
            for (Type type : more) next += next < takes.length && type.equals(takes[next]) ? 1 : 0;
            MethodNode before = oldCode(old);
            MethodNode now = code(there);
            if (next < takes.length || before == null || now == null) continue;
            List<Places.Step> was = Places.steps(before, names);
            if (Places.alike(was, Places.steps(now, null)) > Places.alike(was, steps)) return there;
        }
        return method;
    }

    /** A method of the game the mod was made for, or null. */
    private MethodNode oldCode(Target method) {
        if (source == null || method.desc == null) return null;
        ClassNode node = olds.get(method.owner);
        if (node == null) {
            byte[] content = source.asSource().find(method.owner);
            if (content == null) return null;
            node = new ClassNode();
            new ClassReader(content).accept(node, ClassReader.SKIP_FRAMES);
            olds.put(method.owner, node);
        }
        for (MethodNode one : node.methods) {
            if (one.name.equals(method.name) && one.desc.equals(method.desc)) return one;
        }
        return null;
    }

    /** The one of several methods that takes everything the old one took and the least besides. Null when that is not clear. */
    private MemberInfo closest(List<MemberInfo> all, String desc) {
        if (all.size() == 1 || desc == null) return all.size() == 1 ? all.get(0) : null;
        Type[] need = Type.getArgumentTypes(desc);
        MemberInfo best = null;
        int fewest = Integer.MAX_VALUE;
        for (MemberInfo method : all) {
            Type[] have = Type.getArgumentTypes(method.desc);
            boolean complete = Type.getReturnType(method.desc).getSort() == Type.VOID == (Type.getReturnType(desc).getSort() == Type.VOID);
            int[] from = shapes.match(have, need);
            for (int i = 0; i < from.length; i++) complete &= from[i] >= 0 && have[from[i]].equals(need[i]);
            if (!complete || have.length > fewest) continue;
            best = have.length == fewest ? null : method;
            fewest = have.length;
        }
        return best;
    }

    /**
     * Looks for what now stands in the place of a call that is gone from a method. A loader may have put its own there, which often takes
     * the same things and more. Handlers that only care about the place also accept its neighbours.
     */
    private boolean replaced(Work work, AnnotationNode injector, Spot spot) {
        boolean about = CallHandlers.isAboutCalls(injector);
        if (!about && !injector.desc.equals(INJECT) && !injector.desc.endsWith("/ModifyVariable;")) return false;
        List<?> ats = list(value(injector, "at"));
        if (spot.method == null || spot.old == null || ats.size() != 1 || value(injector, "slice") != null) return false;
        AnnotationNode at = (AnnotationNode) ats.get(0);
        String kind = String.valueOf(value(at, "value"));
        String target = String.valueOf(value(at, "target"));
        Selector selector = kind.matches("INVOKE|INVOKE_ASSIGN|FIELD") ? Selector.parse(work.known(target)) : null;
        MethodNode before = selector == null || selector.owner == null || selector.desc == null ? null : oldCode(spot.old);
        MethodNode now = code(spot.method);
        if (before == null || now == null || value(at, "by") != null) return false;
        List<Places.Step> old = Places.steps(before, names);
        List<Places.Step> steps = Places.steps(now, null);
        int[] same = Places.align(old, steps);
        int skip = value(at, "ordinal") instanceof Integer ? Math.max(0, (Integer) value(at, "ordinal")) : 0;
        boolean after = kind.equals("INVOKE_ASSIGN") || shift(at).equals("AFTER");
        for (int i = 0; i < same.length; i++) {
            if (!is(old.get(i).insn, selector) || skip-- > 0) continue;
            int from = i - 1;
            while (from >= 0 && same[from] < 0) from--;
            int to = i + 1;
            while (to < same.length && same[to] < 0) to++;
            int first = from < 0 ? 0 : same[from] + 1;
            int last = to < same.length ? same[to] : steps.size();
            Places.Step best = null;
            int most = about ? 9 : 0;
            for (int j = first; j < last; j++) {
                int score = likeness(old.get(i).insn, steps.get(j).insn);
                if (score > most) {
                    most = score;
                    best = steps.get(j);
                }
            }
            if (about) {
                if (best == null || !sameUse(injector, old.get(i).insn, best.insn)) continue;
            } else if (best == null && last > first && last - first <= FEW) {
                best = steps.get(after ? last - 1 : first); // nothing alike, but this is what the place holds now
            } else if (best == null && last == first && to < same.length) {
                best = steps.get(last); // nothing at all, so what comes next marks the place
                after = false;
            } else if (best == null && last == first && first > 0) {
                best = steps.get(first - 1);
                after = true;
            }
            if (best == null) continue;
            pointAt(at, best, steps, about && kind.equals("INVOKE_ASSIGN") ? kind : null, after);
            adapted = true;
            return true;
        }
        return false;
    }

    private static boolean is(AbstractInsnNode insn, Selector wanted) {
        if (insn instanceof MethodInsnNode) {
            MethodInsnNode call = (MethodInsnNode) insn;
            return !wanted.field && call.name.equals(wanted.name) && call.desc.equals(wanted.desc) && call.owner.equals(wanted.owner);
        }
        FieldInsnNode access = (FieldInsnNode) insn;
        return access.name.equals(wanted.name) && access.desc.equals(wanted.desc) && access.owner.equals(wanted.owner);
    }

    /** How well one step may stand for another. From 10 on it takes and gives exactly the same. */
    private int likeness(AbstractInsnNode was, AbstractInsnNode is) {
        Type[] needs = Places.takes(was);
        for (int i = 0; i < needs.length; i++) needs[i] = Type.getType(names.desc(needs[i].getDescriptor()));
        Type wanted = Type.getType(names.desc(Places.gives(was).getDescriptor()));
        Type[] takes = Places.takes(is);
        boolean result = Places.gives(is).equals(wanted);
        boolean sameName = was instanceof MethodInsnNode && is instanceof MethodInsnNode && ((MethodInsnNode) was).name.equals(((MethodInsnNode) is).name);
        int score = (sameName ? 3 : 0) + (isLoaders(is) ? 1 : 0);
        if (needs.length > 0 && Arrays.equals(needs, takes)) return score + (result ? 10 : 6);
        int next = 0;
        for (Type type : takes) next += next < needs.length && type.equals(needs[next]) ? 1 : 0;
        return needs.length > 0 && next == needs.length ? score + (result ? 5 : 4) : sameName ? score + 1 : 0;
    }

    private static boolean isLoaders(AbstractInsnNode insn) {
        return insn instanceof MethodInsnNode && ((MethodInsnNode) insn).owner.matches("net/(?:minecraftforge|neoforged)/.*");
    }

    /** Whether a handler for one call can be one for the other without knowing the difference. Changes arguments it counts where that is needed. */
    private static boolean sameUse(AnnotationNode injector, AbstractInsnNode was, AbstractInsnNode is) {
        int moved = Type.getArgumentTypes(((MethodInsnNode) is).desc).length - (was instanceof MethodInsnNode ? Type.getArgumentTypes(((MethodInsnNode) was).desc).length : 0);
        if (injector.desc.endsWith("/ModifyArg;")) {
            Object index = value(injector, "index");
            if (moved != 0 && !(index instanceof Integer && (Integer) index >= 0)) return false;
            if (moved != 0) set(injector, "index", (Integer) index + moved);
            return true;
        }
        return moved == 0 || !injector.desc.matches(".*/Modify(?:Args|Receiver);");
    }

    private static String shift(AnnotationNode at) {
        Object shift = value(at, "shift");
        return shift instanceof String[] ? ((String[]) shift)[1] : "NONE";
    }

    /** @param kind what sort of place it is, when that is more than a call or a field */
    private static void pointAt(AnnotationNode at, Places.Step step, List<Places.Step> all, String kind, boolean after) {
        String target = target(step.insn);
        int before = 0;
        boolean alone = true;
        boolean passed = false;
        for (Places.Step other : all) {
            passed |= other == step;
            if (other == step || !target(other.insn).equals(target)) continue;
            alone = false;
            if (!passed) before++;
        }
        set(at, "value", kind != null ? kind : step.insn instanceof FieldInsnNode ? "FIELD" : "INVOKE");
        set(at, "target", target);
        set(at, "opcode", step.insn instanceof FieldInsnNode ? (Object) step.insn.getOpcode() : null);
        set(at, "ordinal", alone ? null : (Object) before);
        set(at, "shift", after && kind == null ? new String[] {"Lorg/spongepowered/asm/mixin/injection/At$Shift;", "AFTER"} : null);
    }

    private static String target(AbstractInsnNode insn) {
        if (insn instanceof MethodInsnNode) return "L" + ((MethodInsnNode) insn).owner + ";" + ((MethodInsnNode) insn).name + ((MethodInsnNode) insn).desc;
        return "L" + ((FieldInsnNode) insn).owner + ";" + ((FieldInsnNode) insn).name + ":" + ((FieldInsnNode) insn).desc;
    }

    /** What a method calls, in order. Entries look like {@code owner.name}, since shapes change more often than names. */
    private static List<String> calls(MethodNode method, NameMap names) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (!(insn instanceof MethodInsnNode)) continue;
            MethodInsnNode call = (MethodInsnNode) insn;
            Target there = names == null || GameIndex.isJavas(call.owner) ? null : names.method(call.owner, call.name, call.desc);
            calls.add(there != null ? there.owner + "." + there.name : call.owner + "." + call.name);
        }
        return calls;
    }

    /**
     * Looks for the code around a place in another method of the same class, for when the game's authors split a method up.
     * Returns null when it is not clear where it went.
     */
    private Spot moved(Work work, AnnotationNode injector, Spot spot) {
        List<?> ats = list(value(injector, "at"));
        if (source == null || spot.method == null || spot.old == null || ats.size() != 1 || value(injector, "slice") != null) return null;
        AnnotationNode at = (AnnotationNode) ats.get(0);
        Object written = value(at, "target");
        Selector selector = written == null || !String.valueOf(value(at, "value")).startsWith("INVOKE") ? null : Selector.parse(work.known(written.toString()));
        if (selector == null || selector.owner == null || selector.desc == null || selector.field) return null;
        MethodNode before = oldCode(spot.old);
        if (before == null) return null;
        Target there = names.method(selector.owner, selector.name, selector.desc);
        ClassNode now = targetNode(spot.method.owner.name);
        if (there == null || now == null) return null;
        String wanted = there.owner + "." + there.name;
        Map<String, Integer> near = new HashMap<>(); // the closer, the more it counts, and what comes next a bit more
        List<String> around = calls(before, names);
        int place = around.indexOf(wanted);
        if (place < 0) return null;
        for (int i = Math.max(0, place - NEAR); i < Math.min(around.size(), place + NEAR + 1); i++) {
            near.merge(around.get(i), (NEAR + 1 - Math.abs(i - place)) * 2 + (i > place ? 1 : 0), Math::max);
        }
        near.remove(wanted);
        MethodNode best = null;
        int most = 0;
        boolean clear = false;
        for (MethodNode method : now.methods) {
            Set<String> calls = new HashSet<>(calls(method, null));
            if (!calls.contains(wanted) || method.name.startsWith("<")) continue;
            int score = 0;
            for (String call : calls) score += near.getOrDefault(call, 0);
            clear = score != most && (clear || score > most);
            if (score <= most) continue;
            most = score;
            best = method;
        }
        if (best == null || !clear) return null;
        MemberInfo method = host.get(spot.method.owner.name).methods.get(best.name + best.desc);
        if (method == null || method.isStatic() != spot.method.isStatic()) return null;
        adapted = true;
        set(at, "ordinal", null);
        return new Spot(Selector.write(null, best.name, "", best.desc, false), method, spot.expected, spot.old);
    }

    /** Translates where inside the method a handler goes, and says whether that place is still there. */
    private boolean points(Work work, AnnotationNode injector, Spot spot) {
        boolean exact = CallHandlers.isAboutCalls(injector);
        for (int i = 0; injector.values != null && i < injector.values.size(); i += 2) {
            for (Object item : list(injector.values.get(i + 1))) {
                if (item instanceof AnnotationNode && !point(work, (AnnotationNode) item, spot, exact)) return false;
            }
        }
        return true;
    }

    private boolean point(Work work, AnnotationNode node, Spot spot, boolean exact) {
        if (!node.desc.equals(AT)) {
            // A slice holds two more places. Losing one of those only widens the search.
            for (int i = 0; node.values != null && i < node.values.size(); i += 2) {
                for (Object item : list(node.values.get(i + 1))) {
                    if (item instanceof AnnotationNode && !point(work, (AnnotationNode) item, spot, false)) return false;
                }
            }
            return true;
        }
        Object written = value(node, "target");
        if (written == null || written.toString().isEmpty()) return true;
        String text = work.known(written.toString());
        MethodNode code = spot.method == null ? null : code(spot.method);
        int ordinal = value(node, "ordinal") instanceof Integer ? Math.max(0, (Integer) value(node, "ordinal")) : 0;
        if (String.valueOf(value(node, "value")).equals("NEW") || text.matches("L?[\\w/$]+;?") && text.contains("/")) {
            String type = text.replaceAll("^\\(.*\\)", "").replaceAll("^L|;$", "").replace('.', '/');
            String there = names.cls(type);
            if (there == null) return false;
            String expected = text.startsWith("(") ? names.desc(text) : null;
            set(node, "target", expected == null ? there : expected);
            if (code == null || expected == null) return true;
            String takes = expected.substring(0, expected.indexOf(')') + 1);
            Seen seen = new Seen();
            for (AbstractInsnNode insn : code.instructions) {
                if (insn.getOpcode() != INVOKESPECIAL || !((MethodInsnNode) insn).name.equals("<init>") || !((MethodInsnNode) insn).owner.equals(there)) continue;
                String now = ((MethodInsnNode) insn).desc;
                seen.add(now.equals(takes + "V"), true, there, now.substring(0, now.length() - 1) + "L" + there + ";");
            }
            return seen.at(ordinal, node, spot, exact, there, expected, call -> call.now);
        }
        Selector selector = Selector.parse(text);
        if (selector == null) return true;
        boolean field = selector.field || String.valueOf(value(node, "value")).equals("FIELD");
        String owner = selector.owner == null ? work.from.get(0) : selector.owner;
        String newOwner = names.cls(owner);
        String type = selector.desc == null ? field ? "I" : "()V" : selector.desc;
        Target there = newOwner == null ? null : field ? names.field(owner, selector.name, type) : names.method(owner, selector.name, type);
        String expected = selector.desc == null ? null : names.desc(selector.desc);
        if (there != null) {
            if (code == null) {
                set(node, "target", Selector.write(selector.owner == null ? null : newOwner, there.name, selector.amount, expected, field));
                return true;
            }
            String brief = selector.owner == null ? null : newOwner;
            if (place(code, field, newOwner, there.name, expected, ordinal, node, spot, exact, brief, selector.amount)) return true;
        }
        if (code == null || rules == null || expected == null) return false;
        for (Rules.Use use : field ? rules.field(owner, selector.name, type) : rules.method(owner, selector.name, type)) {
            // Only what is done in one step can take the place of what was one step.
            if (!use.then.isEmpty() || use.kind != Rules.Use.Kind.METHOD && use.kind != Rules.Use.Kind.FIELD) continue;
            if (place(code, use.kind == Rules.Use.Kind.FIELD, use.owner, use.name, expected, ordinal, node, spot, exact, use.owner, selector.amount)) return true;
        }
        return false;
    }

    /** Looks for calls of a method, or uses of a field, and has the annotation name the right one. */
    private boolean place(MethodNode code, boolean field, String owner, String name, String expected, int ordinal, AnnotationNode node, Spot spot, boolean exact,
            String written, String amount) {
        Seen seen = new Seen();
        for (AbstractInsnNode insn : code.instructions) {
            if (field && insn instanceof FieldInsnNode) {
                FieldInsnNode use = (FieldInsnNode) insn;
                if (!use.name.equals(name) || !related(use.owner, owner)) continue;
                boolean gets = use.getOpcode() == GETFIELD || use.getOpcode() == GETSTATIC;
                seen.add(expected == null || use.desc.equals(expected), use.getOpcode() == GETSTATIC || use.getOpcode() == PUTSTATIC, use.owner, gets ? "()" + use.desc : "(" + use.desc + ")V");
            } else if (!field && insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (!call.name.equals(name) || !related(call.owner, owner)) continue;
                seen.add(expected == null || call.desc.equals(expected), call.getOpcode() == INVOKESTATIC, call.owner, call.desc);
            }
        }
        return seen.at(ordinal, node, spot, exact, owner, expected, call -> {
            String desc = !field ? call.now : call.now.startsWith("()") ? call.now.substring(2) : call.now.substring(1, call.now.length() - 2);
            return Selector.write(written == null ? null : call.owner, name, amount, expected == null ? null : desc, field);
        });
    }

    /** The calls found in a method: those that look as the mod expects, and others of the same name. */
    private final class Seen {
        private final List<CallHandlers.Call> same = new ArrayList<>();
        private final List<CallHandlers.Call> other = new ArrayList<>();

        void add(boolean expected, boolean isStatic, String owner, String desc) {
            (expected ? same : other).add(new CallHandlers.Call(isStatic, owner, desc, desc));
        }

        /** Settles on one of them. Returns false when it is not there. */
        boolean at(int ordinal, AnnotationNode node, Spot spot, boolean exact, String owner, String expected, java.util.function.Function<CallHandlers.Call, String> text) {
            CallHandlers.Call found = null;
            if (same.size() > ordinal) {
                found = same.get(ordinal);
                for (CallHandlers.Call call : same) {
                    if (call.owner.equals(owner)) found = call; // the way the mod wrote it, where both are there
                }
            } else if (other.size() > ordinal) {
                CallHandlers.Call call = other.get(ordinal);
                adapted = true;
                String before = expected;
                if (before == null) return false;
                if (!before.startsWith("(")) before = call.now.startsWith("()") ? "()" + before : "(" + before + ")V";
                found = new CallHandlers.Call(call.isStatic, call.owner, before, call.now);
            }
            if (found == null) return false;
            set(node, "target", text.apply(found));
            if (exact) spot.sees(found);
            return true;
        }
    }

    /** Calls name the class they go through, which may be above or below the one the mod names. */
    private boolean related(String one, String other) {
        return one.equals(other) || host.isKind(one, other) || host.isKind(other, one);
    }

    /** A class of the host with its code, or null. */
    private ClassNode targetNode(String name) {
        ClassNode node = targets.get(name);
        if (node == null) {
            byte[] content = host.asSource().find(name);
            if (content == null) return null;
            node = new ClassNode();
            new ClassReader(content).accept(node, ClassReader.SKIP_FRAMES);
            targets.put(name, node);
        }
        return node;
    }

    private MethodNode code(MemberInfo method) {
        ClassNode node = targetNode(method.owner.name);
        if (node == null) return null;
        for (MethodNode candidate : node.methods) {
            if (candidate.name.equals(method.name) && candidate.desc.equals(method.desc)) return candidate;
        }
        return null;
    }

    /** Makes a handler take what its method takes now. Returns false when that cannot be done safely. */
    private boolean fit(Work work, MethodNode handler, AnnotationNode injector, Spot spot, List<MethodNode> added) {
        Type[] takes = Type.getArgumentTypes(handler.desc);
        if (!injector.desc.equals(INJECT)) {
            if (spot == null) return false;
            Type[] mapped = new Type[takes.length];
            for (int i = 0; i < mapped.length; i++) mapped[i] = Type.getType(names.desc(takes[i].getDescriptor()));
            return calls.fit(work.node, handler, injector, mapped, Type.getReturnType(names.desc(handler.desc)), spot.call, spot.expected, spot.method == null ? null : spot.method.desc, added);
        }
        int callback = Locals.callback(takes);
        if (callback == 0) return true;
        if (spot == null || callback == takes.length) return false;
        for (int i = callback + 1; i < takes.length; i++) {
            if (Locals.mark(handler, i, null) == null) return false;
        }
        int extra = takes.length - callback - 1;
        boolean returns = takes[callback].getClassName().endsWith("Returnable");
        if (returns == spot.method.desc.endsWith("V")) return false;
        Type[] have = Type.getArgumentTypes(spot.method.desc);
        Type[] need = new Type[callback];
        for (int i = 0; i < callback; i++) need[i] = Type.getType(names.desc(takes[i].getDescriptor()));
        int[] from = shapes.match(have, need);
        for (int i = 0; i < callback; i++) {
            if (from[i] < 0 && !Shapes.isPrimitive(need[i]) && !shapes.canMake(need[i])) return false; // nothing would be there, and the handler does not expect that
        }
        Type[] all = Arrays.copyOf(have, have.length + 1 + extra);
        int[] where = Arrays.copyOf(from, takes.length);
        for (int i = callback; i < takes.length; i++) {
            where[i] = have.length + i - callback;
            all[where[i]] = Type.getType(names.desc(takes[i].getDescriptor()));
        }
        boolean isStatic = (handler.access & ACC_STATIC) != 0;
        MethodNode front = new MethodNode(handler.access, handler.name, Type.getMethodDescriptor(Type.VOID_TYPE, all), null, null);
        front.visibleAnnotations = handler.visibleAnnotations;
        front.invisibleAnnotations = handler.invisibleAnnotations;
        handler.visibleAnnotations = null;
        handler.invisibleAnnotations = null;
        if (extra > 0) {
            int[] marked = where.clone();
            Arrays.fill(marked, 0, callback, have.length); // only what comes behind the callback has marks that matter
            front.visibleParameterAnnotations = moved(handler.visibleParameterAnnotations, marked, -1, all.length);
            front.invisibleParameterAnnotations = moved(handler.invisibleParameterAnnotations, marked, -1, all.length);
        }
        handler.visibleParameterAnnotations = null;
        handler.invisibleParameterAnnotations = null;
        handler.visibleAnnotableParameterCount = handler.invisibleAnnotableParameterCount = 0;
        handler.name = Unique.prefix(modId, work.node.name) + handler.name;
        handler.access = handler.access & ~(ACC_PUBLIC | ACC_PROTECTED) | ACC_PRIVATE;
        front.visitCode();
        int first = isStatic ? 0 : 1;
        int[] local = new int[all.length];
        for (int i = 0, at = first; i < all.length; at += all[i++].getSize()) local[i] = at;
        int[] used = where;
        shapes.around(front, isStatic ? null : work.node.name, work.node.version, all, used, first, Type.VOID_TYPE, () -> {
            if (!isStatic) front.visitVarInsn(ALOAD, 0);
            for (int i = 0; i < callback; i++) {
                if (used[i] < 0) {
                    shapes.fill(front, need[i]);
                } else {
                    front.visitVarInsn(all[used[i]].getOpcode(ILOAD), local[used[i]]);
                    shapes.convert(front, all[used[i]], need[i]);
                }
            }
            for (int i = callback; i < used.length; i++) front.visitVarInsn(all[used[i]].getOpcode(ILOAD), local[used[i]]);
            front.visitMethodInsn(isStatic ? INVOKESTATIC : INVOKESPECIAL, work.node.name, handler.name, handler.desc, (work.node.access & ACC_INTERFACE) != 0);
        });
        front.visitInsn(RETURN);
        front.visitMaxs(0, 0);
        added.add(front);
        return true;
    }
}
