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
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String[] LISTS = {"mixins", "client", "server"};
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
    private boolean adapted;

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
            notes.add(Notes.Kind.MIXIN, node.name + "." + what);
        }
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
        for (Iterator<MethodNode> it = node.methods.iterator(); it.hasNext(); ) {
            MethodNode method = it.next();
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
            if (injector != null && (needsLost(node, method) || !allowed(node, injector) || !inject(work, method, injector, added))) {
                work.drop(method.name + method.desc);
                it.remove();
                if (unwanted.contains("whole " + name)) {
                    result.classes.remove(name);
                    return false;
                }
            }
        }
        node.methods.addAll(added);
        startValues(work);
        if (only == null) nameShadows(work);
        put(node);
        return true;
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
    private boolean allowed(ClassNode node, AnnotationNode injector) {
        if (!interfaces && (node.access & ACC_INTERFACE) != 0) return false;
        if (constructors || !injector.desc.equals(INJECT)) return true;
        boolean constructor = false;
        for (Object text : list(value(injector, "method"))) constructor |= text.toString().contains("<init>");
        if (!constructor) return true;
        for (Object at : list(value(injector, "at"))) {
            if (!String.valueOf(value((AnnotationNode) at, "value")).matches("RETURN|TAIL")) return false;
        }
        return true;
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
            if (there == null || target != null && !target.methods.containsKey(there.name + names.desc(method.desc))) continue;
            result.renamed.put(work.node.name + "." + method.name + method.desc, there.name);
            return true;
        }
        work.drop(method.name + method.desc);
        return false;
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
        List<Spot> spots = new ArrayList<>();
        for (Object text : list(value(injector, "method"))) spots(work, work.known(text.toString()), spots);
        for (java.util.ListIterator<Spot> it = spots.listIterator(); it.hasNext(); ) {
            Spot spot = it.next();
            if (points(work, injector, spot)) continue;
            Spot moved = injector.desc.equals(INJECT) ? moved(work, injector, spot) : null;
            if (moved != null && points(work, injector, moved)) it.set(moved);
            else it.remove();
        }
        if (spots.isEmpty()) return false;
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
            if (!spot.sameShape(changed)) return fit(work, handler, injector, null, added);
        }
        return fit(work, handler, injector, changed, added);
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
        if (there == null) return null;
        String expected = desc == null ? null : names.desc(desc);
        if (target == null) return new Spot(Selector.write(null, there.name, selector.amount, selector.desc == null ? null : expected, false), null, expected);
        MemberInfo found = expected == null ? null : target.methods.get(there.name + expected);
        if (found == null) found = target.methods.get(there.name + there.desc);
        if (found == null) found = closest(target.methodsNamed(there.name), expected);
        if (found == null) return null;
        boolean brief = selector.desc == null && found.desc.equals(expected) && target.methodsNamed(there.name).size() == 1;
        return new Spot(Selector.write(null, there.name, selector.amount, brief ? null : found.desc, false), found, expected, desc == null ? null : new Target(from, selector.name, desc));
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
        byte[] content = source.asSource().find(spot.old.owner);
        if (content == null) return null;
        ClassNode before = new ClassNode();
        new ClassReader(content).accept(before, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        Target there = names.method(selector.owner, selector.name, selector.desc);
        ClassNode now = targetNode(spot.method.owner.name);
        if (there == null || now == null) return null;
        String wanted = there.owner + "." + there.name;
        Map<String, Integer> near = new HashMap<>(); // the closer, the more it counts, and what comes next a bit more
        for (MethodNode method : before.methods) {
            if (!method.name.equals(spot.old.name) || !method.desc.equals(spot.old.desc)) continue;
            List<String> calls = calls(method, names);
            int place = calls.indexOf(wanted);
            if (place < 0) return null;
            for (int i = Math.max(0, place - NEAR); i < Math.min(calls.size(), place + NEAR + 1); i++) {
                near.merge(calls.get(i), (NEAR + 1 - Math.abs(i - place)) * 2 + (i > place ? 1 : 0), Math::max);
            }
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
            new ClassReader(content).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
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
        int callback = 0;
        while (callback < takes.length && !takes[callback].getClassName().contains("CallbackInfo")) callback++;
        if (callback == 0) return true;
        if (spot == null || callback != takes.length - 1) return false;
        boolean returns = takes[callback].getClassName().endsWith("Returnable");
        if (returns == spot.method.desc.endsWith("V")) return false;
        Type[] have = Type.getArgumentTypes(spot.method.desc);
        Type[] need = new Type[callback];
        for (int i = 0; i < callback; i++) need[i] = Type.getType(names.desc(takes[i].getDescriptor()));
        int[] from = shapes.match(have, need);
        for (int i = 0; i < callback; i++) {
            if (from[i] < 0 && !Shapes.isPrimitive(need[i]) && !shapes.canMake(need[i])) return false; // nothing would be there, and the handler does not expect that
        }
        Type[] all = Arrays.copyOf(have, have.length + 1);
        all[have.length] = takes[callback];
        boolean isStatic = (handler.access & ACC_STATIC) != 0;
        MethodNode front = new MethodNode(handler.access, handler.name, Type.getMethodDescriptor(Type.VOID_TYPE, all), null, null);
        front.visibleAnnotations = handler.visibleAnnotations;
        front.invisibleAnnotations = handler.invisibleAnnotations;
        handler.visibleAnnotations = null;
        handler.invisibleAnnotations = null;
        handler.name = Unique.prefix(modId, work.node.name) + handler.name;
        handler.access = handler.access & ~(ACC_PUBLIC | ACC_PROTECTED) | ACC_PRIVATE;
        front.visitCode();
        int first = isStatic ? 0 : 1;
        int[] local = new int[all.length];
        for (int i = 0, at = first; i < all.length; at += all[i++].getSize()) local[i] = at;
        int[] used = Arrays.copyOf(from, callback + 1);
        used[callback] = have.length;
        shapes.around(front, isStatic ? null : work.node.name, work.node.version, all, used, first, Type.VOID_TYPE, () -> {
            if (!isStatic) front.visitVarInsn(ALOAD, 0);
            for (int i = 0; i < used.length - 1; i++) {
                if (used[i] < 0) {
                    shapes.fill(front, need[i]);
                } else {
                    front.visitVarInsn(all[used[i]].getOpcode(ILOAD), local[used[i]]);
                    shapes.convert(front, all[used[i]], need[i]);
                }
            }
            front.visitVarInsn(ALOAD, local[have.length]);
            front.visitMethodInsn(isStatic ? INVOKESTATIC : INVOKESPECIAL, work.node.name, handler.name, handler.desc, (work.node.access & ACC_INTERFACE) != 0);
        });
        front.visitInsn(RETURN);
        front.visitMaxs(0, 0);
        added.add(front);
        return true;
    }
}
