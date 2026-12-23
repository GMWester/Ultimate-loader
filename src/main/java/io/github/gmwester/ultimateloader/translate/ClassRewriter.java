package io.github.gmwester.ultimateloader.translate;

import static org.objectweb.asm.Opcodes.*;

import io.github.gmwester.ultimateloader.game.Added;
import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.ClassSource;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.MemberInfo;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.link.Target;
import io.github.gmwester.ultimateloader.runtime.Gone;
import io.github.gmwester.ultimateloader.util.Files2;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.MethodRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Rewrites a mod's classes so that they fit another game. Everything is given its new name. Where a
 * call no longer fits, it goes to a small method added to the same class, which takes the same
 * arguments and gives back the same type, so the code around it never notices.
 */
public final class ClassRewriter extends Remapper {
    /** The mod replaces a method of the game that is not there any more. */
    private static final Target GONE = new Target("", "", "");
    private static final String OBJECT = "java/lang/Object";
    private static final int NEWEST_CLASS_WITHOUT_STATIC_INTERFACE_METHODS = V1_7;
    private static final String OBJECTS = "[Ljava/lang/Object;";
    /** The game's call, as MixinExtras gives it to a mod that wraps it. */
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";
    private static final String MAKE = "(" + OBJECTS + "L" + OPERATION + ";" + OBJECTS + ")Ljava/lang/Object;";
    private static final java.util.regex.Pattern CALL = java.util.regex.Pattern.compile("L([^;]+);([^(:]+)(\\(.*\\).+)");

    /** The kinds of changes to the game, by what is right when one fails. */
    private enum Change {
        /** Do nothing. */
        NOTHING,
        /** Keep the value the game had. */
        VALUE,
        /** Go on as if the mod had no objection. */
        CONDITION,
        /** Make the call the mod was given, unless it was made already. */
        WRAPPER,
        /** Make the call the mod stands in for. */
        REPLACEMENT
    }

    private final String modId;
    private final String home;
    private final String helper;
    private final NameMap names;
    private final GameIndex source;
    private final GameIndex host;
    private final Notes notes;
    private final StandIns standIns;
    private final Set<String> open = new TreeSet<>();

    private Rules rules;
    private static final java.util.regex.Pattern LOADERS = java.util.regex.Pattern.compile("net/neoforged/|net/minecraftforge/|net/fabricmc/(?:api|fabric|loader)/|cpw/mods/");
    private Set<String> loaderParts;
    /** What mixins add to the game's classes, in the mod's own names. */
    private Added mixedIn = new Added();
    private Map<String, String> renamed = java.util.Collections.emptyMap();
    private Set<String> own = new HashSet<>();
    /** The mod and its old game, in the mod's own names. */
    private GameIndex before;
    /** The mod and its new game, in the new names. */
    private final GameIndex wide;
    private final Shapes shapes;
    private boolean quiet;
    /** The old game's members by their ids. Only looked through when a mod has ids in its texts. */
    private Map<String, MemberInfo> ids;

    /**
     * @param source the game the mod was made for, or null when only its ids are known
     * @param host everything a mod can call where it is going to run
     */
    public ClassRewriter(String modId, NameMap names, GameIndex source, GameIndex host, Notes notes) {
        super(ASM9);
        this.modId = modId;
        this.home = home(modId);
        this.helper = home + "Gone";
        this.names = names;
        this.source = source;
        this.host = host;
        this.notes = notes;
        this.standIns = new StandIns(home, this);
        this.wide = new GameIndex(new OwnClasses(), host.asSource());
        this.shapes = new Shapes(wide, helper);
    }

    /** @param more what this mod and those it needs add to the game's classes, in the mod's own names */
    ClassRewriter adding(Added more) {
        mixedIn = more;
        wide.with(more.under(names::cls));
        return this;
    }

    /** Where a mod gets the classes this loader adds to it. */
    static String home(String modId) {
        return "ultimateloader/gone/" + modId.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_]", "_") + "/";
    }

    /** The mod's classes and the stand-ins, as they will look in the new game. */
    private final class OwnClasses implements GameIndex.Outlines {
        @Override
        public ClassInfo outline(String name) {
            if (rules != null && name.startsWith(shapes.place())) return rules.shims().outline(Shims.PLACE + name.substring(shapes.place().length()), shapes.place());
            ClassInfo old = own.contains(name) ? before.get(name)
                    : standIns.isStandIn(name) && source != null ? source.get(name.substring(home.length())) : null;
            if (old == null) return null;
            List<String> interfaces = new ArrayList<>();
            for (String i : old.interfaces) interfaces.add(map(i));
            return old.under(name, old.superName == null ? null : map(old.superName), interfaces);
        }

        @Override
        public byte[] find(String name) {
            return null;
        }

        @Override
        public Set<String> names() {
            return own;
        }
    }

    ClassRewriter rules(Rules rules) {
        this.rules = rules;
        shapes.rules(rules);
        return this;
    }

    /** Helpers that code already prepared elsewhere calls. */
    ClassRewriter shims(Set<String> needed) {
        shapes.shims.addAll(needed);
        return this;
    }

    /** Gives some of the mod's own members a set name: {@code owner.name + desc} for methods, {@code owner.name} for fields. */
    ClassRewriter rename(Map<String, String> members) {
        renamed = members;
        return this;
    }

    public Rewritten rewrite(final Map<String, byte[]> classes) {
        own = classes.keySet();
        ClassSource mod = new ClassSource() {
            @Override
            public byte[] find(String name) {
                return classes.get(name);
            }

            @Override
            public Set<String> names() {
                return classes.keySet();
            }
        };
        before = (source == null ? new GameIndex(mod) : new GameIndex(mod, source.asSource())).with(mixedIn);
        Map<String, ClassNode> nodes = new LinkedHashMap<>();
        Map<String, byte[]> result = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
            try {
                ClassNode node = new ClassNode();
                new ClassReader(entry.getValue()).accept(new OneClass(node), 0);
                nodes.put(entry.getKey(), node);
            } catch (RuntimeException e) {
                // Not a class any Java can read. Leave it be, as the original loader would.
                notes.add(Notes.Kind.METHOD, entry.getKey() + " (" + e + ")");
                result.put(entry.getKey(), entry.getValue());
            }
        }
        result.putAll(standIns.write(source, wide, shapes));
        MethodGuard guard = new MethodGuard(nodes, result, host, helper, modId, notes, rules, shapes);
        for (ClassNode node : nodes.values()) {
            guard.check(node);
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            result.put(node.name, writer.toByteArray());
        }
        if (rules != null) {
            Set<String> needed = new java.util.TreeSet<>();
            for (String shim : shapes.shims) rules.shims().addNeeded(shim, needed);
            for (String shim : needed) result.put(shapes.place() + shim.substring(Shims.PLACE.length()), rules.shims().write(shim, shapes.place(), open));
        }
        if (!classes.isEmpty()) result.put(helper, helperClass());
        return new Rewritten(result, open);
    }

    private byte[] helperClass() {
        final String original = Type.getInternalName(Gone.class);
        try (InputStream in = Gone.class.getResourceAsStream("Gone.class")) {
            ClassWriter writer = new ClassWriter(0);
            new ClassReader(Files2.readAll(in)).accept(new ClassRemapper(writer, new Remapper(ASM9) {
                @Override
                public String map(String name) {
                    return name.equals(original) ? helper : name;
                }
            }), 0);
            return writer.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("The loader file is damaged.", e);
        }
    }

    // Names.

    @Override
    public String map(String name) {
        if (own.contains(name)) return name;
        if (rules != null && rules.isForced(name)) return shapes.at(rules.cls(name));
        String there = names.cls(name);
        if (there != null && !isLostLibrary(name, there)) return there;
        String instead = rules == null ? null : rules.cls(name);
        if (instead != null) return shapes.at(instead);
        if (quiet) return OBJECT;
        notes.add(Notes.Kind.CLASS, name);
        return standIns.nameFor(name);
    }

    /** Whether a class belonged to something else the mod was made with, such as an old Fabric API, and is not here. */
    private boolean isLostLibrary(String name, String there) {
        return source != null && name.equals(there) && !name.startsWith("net/minecraft/") && !name.startsWith("com/mojang/")
                && !GameIndex.isJavas(name) && !standIns.isStandIn(name) && host.get(name) == null && (source.get(name) != null || isLoaders(name));
    }

    /** Whether a class can only have come from a part of a mod loader that the host has as well. */
    private boolean isLoaders(String name) {
        if (!LOADERS.matcher(name).lookingAt()) return false;
        if (loaderParts == null) {
            loaderParts = new HashSet<>();
            for (String one : host.asSource().names()) {
                if (LOADERS.matcher(one).lookingAt()) loaderParts.add(part(one));
            }
        }
        return loaderParts.contains(part(name));
    }

    /** The first three folders of a class. */
    private static String part(String name) {
        int end = 0;
        for (int i = 0; i < 3 && end >= 0; i++) end = name.indexOf('/', end + 1);
        return end < 0 ? name : name.substring(0, end);
    }

    /** Whether a rule names another class for one that is gone. Its members are looked for there under the same names. */
    private boolean isReplaced(String name) {
        return rules != null && rules.cls(name) != null && (rules.isForced(name) || names.cls(name) == null || isLostLibrary(name, names.cls(name)));
    }

    private boolean namesReplaced(String desc) {
        List<Type> types = new ArrayList<>(java.util.Arrays.asList(Type.getArgumentTypes(desc)));
        types.add(Type.getReturnType(desc));
        for (Type type : types) {
            Type plain = type.getSort() == Type.ARRAY ? type.getElementType() : type;
            if (plain.getSort() == Type.OBJECT && isReplaced(plain.getInternalName())) return true;
        }
        return false;
    }

    private Target method(String from, String method, String desc) {
        Target there = names.method(from, method, desc);
        return (there == null || there.owner.equals(from) || rules != null && rules.isForced(from)) && isReplaced(from) ? new Target(map(from), method, mapMethodDesc(desc)) : there;
    }

    /** Type notes for reflection. Something missing in there is no reason to put up a stand-in. */
    @Override
    public String mapSignature(String signature, boolean typeSignature) {
        boolean before = quiet;
        quiet = true;
        try {
            return super.mapSignature(signature, typeSignature);
        } catch (RuntimeException e) {
            return null; // broken by an obfuscator, and nothing depends on it
        } finally {
            quiet = before;
        }
    }

    @Override
    public String mapFieldName(String owner, String name, String desc) {
        return renamed.getOrDefault(owner + "." + name, name);
    }

    @Override
    public String mapMethodName(String owner, String name, String desc) {
        String set = renamed.get(owner + "." + name + desc);
        if (set != null) return set;
        Target above = own.contains(owner) ? overrides(owner, name, desc) : null;
        return above == null || above == GONE ? name : above.name;
    }

    /** What the member with an id is called now, or null when it is gone. Ids are never used twice, so they do not need an owner. */
    private String nameOf(String id) {
        if (source == null) return null;
        if (ids == null) {
            ids = new HashMap<>();
            for (String name : source.asSource().names()) {
                if (!name.startsWith("net/minecraft/") && !name.startsWith("com/mojang/")) continue;
                ClassInfo info = source.get(name);
                for (MemberInfo member : info.methods.values()) if (Evidence.isId(member.name)) ids.putIfAbsent(member.name, member);
                for (MemberInfo member : info.fields.values()) if (Evidence.isId(member.name)) ids.putIfAbsent(member.name, member);
            }
        }
        MemberInfo member = ids.get(id);
        if (member == null) return null;
        Target there = member.desc.startsWith("(") ? names.method(member.owner.name, id, member.desc) : names.field(member.owner.name, id, member.desc);
        return there == null ? null : there.name;
    }

    /** The game method a class takes the place of, as it is in the new game. Null when it is the mod's own idea. */
    Target overrides(String owner, String name, String desc) {
        if (name.charAt(0) == '<') return null;
        String unknownParent = null;
        for (ClassInfo above : before.lineage(owner)) {
            if (GameIndex.isJavas(above.name)) continue;
            if (own.contains(above.name)) {
                for (String parent : above.parents()) {
                    if (unknownParent == null && !own.contains(parent) && !GameIndex.isJavas(parent) && before.get(parent) == null) unknownParent = parent;
                }
                continue;
            }
            MemberInfo method = above.methods.get(name + desc);
            if (method == null || method.isPrivate() || method.isStatic()) continue;
            Target there = names.method(above.name, name, desc);
            return there == null ? GONE : there;
        }
        if (unknownParent == null || !isId(name)) return null;
        Target there = names.method(unknownParent, name, desc);
        return there == null ? GONE : there;
    }

    /** Whether a name is one of the numbers Fabric and Forge hand out, and so can only mean the game's. */
    static boolean isId(String name) {
        return name.matches("(?:method|field|comp)_\\d+|(?:func|field)_\\d+_\\w*|[mf]_\\d+_");
    }

    // Finding the other end of a call.

    /** An instruction that has the same effect on the stack as the one it replaces. */
    private static final class Call {
        final int opcode;
        final String owner;
        final String name;
        final String desc;
        final boolean itf;
        /** Gives back the finished object instead of filling in one that was already there. */
        final boolean makes;

        Call(int opcode, String owner, String name, String desc, boolean itf, boolean makes) {
            this.opcode = opcode;
            this.owner = owner;
            this.name = name;
            this.desc = desc;
            this.itf = itf;
            this.makes = makes;
        }
    }

    /** The class outside the mod that a member is looked up in: the one declaring it if that can be seen, else the nearest. */
    private String outside(String owner, String member, boolean method) {
        String nearest = null;
        for (ClassInfo above : before.lineage(owner)) {
            if (own.contains(above.name)) {
                for (String parent : above.parents()) {
                    if (nearest == null && !own.contains(parent) && !parent.equals(OBJECT)) nearest = parent;
                }
                continue;
            }
            if ((method ? above.methods : above.fields).containsKey(member)) return above.name;
        }
        return nearest == null ? owner : nearest;
    }

    /** The mod's own class that declares a member, or null. */
    private String inside(String owner, String member, boolean method) {
        if (!own.contains(owner)) return null;
        for (ClassInfo above : before.lineage(owner)) {
            if (!own.contains(above.name)) {
                if ((method ? above.methods : above.fields).containsKey(member)) return null;
                continue;
            }
            if ((method ? above.methods : above.fields).containsKey(member)) return above.name;
        }
        return null;
    }

    private static Type[] arguments(String desc) {
        return Type.getArgumentTypes(desc);
    }

    /** Rewrites one class. */
    private final class OneClass extends ClassRemapper {
        private final ClassNode node;
        private String name;
        private String superName;
        private String newSuper;
        private boolean itf;
        private final Set<String> declared = new HashSet<>();
        /** Those of them whose shape names a class that is another one now. */
        private final Set<String> bent = new HashSet<>();
        private final List<String[]> forwards = new ArrayList<>();
        /** A rule, and the name and shape of the method of the mod it is for. */
        private final List<Object[]> successors = new ArrayList<>();
        private final Map<String, String> added = new HashMap<>();
        /** Methods that code outside the mod calls, by new name + desc. */
        private final Set<String> entered = new HashSet<>();

        OneClass(ClassNode node) {
            super(ASM9, node, ClassRewriter.this);
            this.node = node;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            this.name = name;
            this.superName = superName;
            this.className = name;
            itf = (access & ACC_INTERFACE) != 0;
            newSuper = superName == null ? null : map(superName);
            List<String> newInterfaces = new ArrayList<>();
            ClassInfo parent = newSuper == null ? null : wide.get(newSuper);
            if (!itf && parent != null && parent.isInterface()) {
                newInterfaces.add(newSuper);
                newSuper = OBJECT;
            } else if (parent != null && parent.isFinal() && !own.contains(newSuper)) {
                open.add(newSuper);
            }
            if (interfaces != null) {
                for (String i : interfaces) {
                    String there = map(i);
                    if (standIns.covers(i)) standIns.usedAsInterface(i);
                    ClassInfo info = wide.get(there);
                    if (info == null || info.isInterface()) {
                        if (!newInterfaces.contains(there)) newInterfaces.add(there);
                    } else if (!itf && OBJECT.equals(newSuper)) {
                        newSuper = there;
                        if (info.isFinal()) open.add(there);
                    } else {
                        notes.add(Notes.Kind.CLASS, i);
                    }
                }
            }
            cv.visit(version, access, name, mapSignature(signature, false), newSuper, newInterfaces.toArray(new String[0]));
        }

        @Override
        public void visitInnerClass(String name, String outer, String inner, int access) {
            quiet = true;
            try {
                if (own.contains(name) || !map(name).equals(OBJECT)) super.visitInnerClass(name, outer, inner, access);
            } finally {
                quiet = false;
            }
        }

        @Override
        public MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
            boolean canOverride = (access & (ACC_STATIC | ACC_PRIVATE)) == 0 && method.charAt(0) != '<';
            Target above = canOverride ? overrides(name, method, desc) : null;
            String newName = above == null || above == GONE ? method : above.name;
            newName = renamed.getOrDefault(name + "." + method + desc, newName);
            String newDesc = mapMethodDesc(desc);
            boolean isBent = method.charAt(0) != '<' && namesReplaced(desc);
            if (!declared.add(newName + newDesc)) {
                // Two classes the mod had a method for each are one class now, and so are the methods. The one written for that class stays.
                if (isBent || !bent.remove(newName + newDesc)) return null;
                String same = newName + newDesc;
                node.methods.removeIf(m -> same.equals(m.name + m.desc));
            }
            if (isBent) bent.add(newName + newDesc);
            if (above != null && above != GONE) {
                if (!above.desc.equals(newDesc)) forwards.add(new String[] {newName, newDesc, above.desc});
                MemberInfo there = wide.method(above.owner, above.name, above.desc);
                if (there != null && there.isFinal()) open(there);
            }
            if (canOverride && (above != null || isAnswer(newName, newDesc))) entered.add(newName + newDesc);
            if (above == GONE && rules != null) {
                for (Rules.Instead instead : rules.successors(outside(name, method + desc, true), method, desc)) successors.add(new Object[] {instead, newName, newDesc});
            }
            MethodVisitor mv = cv.visitMethod(access, newName, newDesc, mapSignature(signature, false), exceptions == null ? null : mapTypes(exceptions));
            return new Body(mv, method);
        }

        @Override
        public void visitEnd() {
            for (String[] forward : forwards) {
                if (declared.add(forward[0] + forward[2])) forward(forward[0], forward[1], forward[2]);
            }
            for (Object[] successor : successors) {
                Rules.Use now = ((Rules.Instead) successor[0]).method;
                if (declared.add(now.name + now.desc)) succeed((Rules.Instead) successor[0], (String) successor[1], (String) successor[2]);
            }
            super.visitEnd();
            for (MethodNode method : node.methods) findLater(method);
            for (MethodNode method : node.methods) {
                if (rules != null && rules.isSkipped(name + "." + method.name) && (method.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0) skip(method);
            }
            for (MethodNode method : new ArrayList<>(node.methods)) {
                Change handler = change(method);
                // What Java adds to connect two shapes of a method only calls the real one, and Mixin wants to recognise it.
                // And what makes the game's call for a mod has to let the game's errors through.
                boolean connects = (method.access & ACC_BRIDGE) != 0 || node.interfaces.contains(OPERATION);
                if (handler != null || !connects && entered.contains(method.name + method.desc)) guard(method, handler);
            }
            dropHandlers();
            if (!added.isEmpty() && itf && (node.version & 0xFFFF) <= NEWEST_CLASS_WITHOUT_STATIC_INTERFACE_METHODS) node.version = V1_8;
        }

        /** Leaves nothing of a method that is only there to refuse other versions. */
        private void skip(MethodNode method) {
            method.instructions.clear();
            method.tryCatchBlocks.clear();
            method.localVariables = null;
            Type result = Type.getReturnType(method.desc);
            Shapes.empty(method, result);
            method.visitInsn(result.getOpcode(IRETURN));
            notes.remark("It says that it does not support this version, and was made to try anyway.");
        }

        /**
         * Event buses refuse a class altogether when one of its handlers is for an event that cannot happen, or can never be called.
         * Forge used to pass over those, and over classes that have none.
         */
        private void dropHandlers() {
            boolean marked = node.visibleAnnotations != null && node.visibleAnnotations.stream().anyMatch(a -> a.desc.endsWith("EventBusSubscriber;"));
            // In Kotlin there can be an object right with the class, and it is that object which listens.
            boolean object = node.fields.stream().anyMatch(f -> (f.access & ACC_STATIC) != 0 && f.name.equals("INSTANCE") && f.desc.equals("L" + name + ";"));
            boolean left = false;
            for (MethodNode method : node.methods) {
                if (method.visibleAnnotations == null) continue;
                Type[] takes = Type.getArgumentTypes(method.desc);
                for (java.util.Iterator<AnnotationNode> it = method.visibleAnnotations.iterator(); it.hasNext(); ) {
                    AnnotationNode mark = it.next();
                    if (!mark.desc.endsWith("/SubscribeEvent;")) continue;
                    String event = takes.length == 1 && takes[0].getSort() == Type.OBJECT ? takes[0].getInternalName() : null;
                    ClassInfo info = event == null ? null : wide.get(event);
                    boolean never = event != null && standIns.isStandIn(event) || info != null && info.isAbstract() && mark.desc.startsWith("Lnet/neoforged/");
                    boolean unreachable = marked && !object && ((method.access & ACC_STATIC) == 0 || (method.access & ACC_PUBLIC) == 0);
                    if (never || unreachable) it.remove();
                    else left = true;
                }
            }
            if (marked && !left) node.visibleAnnotations.removeIf(a -> a.desc.endsWith("EventBusSubscriber;"));
        }

        /** Finds what is left to Java to run later. Nobody is there to catch a failure in that, and the game may wait for it. */
        private void findLater(MethodNode method) {
            for (AbstractInsnNode insn : method.instructions) {
                if (!(insn instanceof InvokeDynamicInsnNode)) continue;
                InvokeDynamicInsnNode made = (InvokeDynamicInsnNode) insn;
                if (!made.bsm.getOwner().equals("java/lang/invoke/LambdaMetafactory")) continue;
                Handle body = (Handle) made.bsmArgs[1];
                if (!body.getOwner().equals(name) || !body.getDesc().endsWith(")V") || body.getTag() == H_NEWINVOKESPECIAL) continue;
                AbstractInsnNode next = insn.getNext();
                while (next != null && !(next instanceof MethodInsnNode) && next.getOpcode() != RETURN && !(next instanceof JumpInsnNode)) next = next.getNext();
                if (next instanceof MethodInsnNode && ((MethodInsnNode) next).owner.startsWith("java/util/concurrent/")) entered.add(body.getName() + body.getDesc());
            }
        }

        /** The game calls the new shape, and this passes it on to what the mod wrote for the old one. */
        private void forward(String method, String desc, String newDesc) {
            Type result = Type.getReturnType(newDesc);
            MethodVisitor mv = cv.visitMethod(ACC_PUBLIC | ACC_SYNTHETIC, method, newDesc, null, null);
            mv.visitCode();
            Type[] takes = arguments(newDesc);
            shapes.around(mv, name, node.version, takes, shapes.match(takes, arguments(desc)), 1, Type.getReturnType(desc), () -> {
                mv.visitVarInsn(ALOAD, 0);
                shapes.push(mv, takes, 1, arguments(desc));
                mv.visitMethodInsn(itf ? INVOKEINTERFACE : INVOKEVIRTUAL, name, method, desc, itf);
            });
            shapes.convert(mv, Type.getReturnType(desc), result);
            mv.visitInsn(result.getOpcode(IRETURN));
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            notes.add(Notes.Kind.FITTED, name + "." + method + desc);
        }

        /** The game calls another method now. It gets one that asks what the mod wrote, and the parent class when that has no answer. */
        private void succeed(Rules.Instead instead, String method, String desc) {
            Rules.Use now = instead.method;
            Type[] takes = arguments(now.desc);
            Type result = Type.getReturnType(now.desc);
            Type[] wants = arguments(desc);
            List<Type> have = new ArrayList<>(java.util.Arrays.asList(takes));
            MethodVisitor mv = cv.visitMethod(ACC_PUBLIC | ACC_SYNTHETIC, now.name, now.desc, null, null);
            mv.visitCode();
            int free = 1;
            for (Type type : takes) free += type.getSize();
            for (Rules.Use value : instead.with) {
                // It may come from what the game hands over.
                Type made = shapes.result(value);
                String full = Type.getMethodDescriptor(made, takes);
                String maker = add("with " + value.owner + "." + value.name + value.desc + full, full, m -> write(m, value, takes, made));
                int local = 1;
                for (Type type : takes) {
                    mv.visitVarInsn(type.getOpcode(ILOAD), local);
                    local += type.getSize();
                }
                mv.visitMethodInsn(INVOKESTATIC, name, maker, full, itf);
                mv.visitVarInsn(made.getOpcode(ISTORE), free);
                free += made.getSize();
                have.add(made);
            }
            Type[] all = have.toArray(new Type[0]);
            shapes.around(mv, name, node.version, all, shapes.match(all, wants), 1, Type.getReturnType(desc), () -> {
                mv.visitVarInsn(ALOAD, 0);
                shapes.push(mv, all, 1, wants);
                mv.visitMethodInsn(itf ? INVOKEINTERFACE : INVOKEVIRTUAL, name, method, desc, itf);
            });
            shapes.convert(mv, Type.getReturnType(desc), result);
            MemberInfo parent = itf ? null : wide.method(newSuper, now.name, now.desc);
            if (parent != null && !parent.isAbstract() && !parent.owner.isInterface() && result.getSort() == Type.OBJECT) {
                Label answered = new Label();
                mv.visitInsn(DUP);
                mv.visitJumpInsn(IFNONNULL, answered);
                mv.visitInsn(POP);
                mv.visitVarInsn(ALOAD, 0);
                int local = 1;
                for (Type type : takes) {
                    mv.visitVarInsn(type.getOpcode(ILOAD), local);
                    local += type.getSize();
                }
                mv.visitMethodInsn(INVOKESPECIAL, newSuper, now.name, now.desc, false);
                mv.visitLabel(answered);
                List<Object> locals = new ArrayList<>();
                locals.add(name);
                for (Type type : have) locals.add(Shapes.frameType(type));
                mv.visitFrame(F_FULL, locals.size(), locals.toArray(), 1, new Object[] {result.getInternalName()});
            }
            mv.visitInsn(result.getOpcode(IRETURN));
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            notes.add(Notes.Kind.FITTED, name + "." + method + desc);
        }

        /** Whether a method is there for a class or interface outside the mod that is not Java's. */
        private boolean isAnswer(String method, String desc) {
            for (ClassInfo above : wide.lineage(name)) {
                if (own.contains(above.name) || GameIndex.isJavas(above.name) || standIns.isStandIn(above.name)) continue;
                MemberInfo there = above.methods.get(method + desc);
                if (there != null && !there.isPrivate() && !there.isStatic()) return true;
            }
            return false;
        }

        /** How Mixin puts this method into the game. Null when it does not, or when there is no way to go on without it. */
        private Change change(MethodNode method) {
            Type[] takes = arguments(method.desc);
            Type result = Type.getReturnType(method.desc);
            for (List<AnnotationNode> annotations : java.util.Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
                if (annotations == null) continue;
                for (AnnotationNode annotation : annotations) {
                    switch (annotation.desc.substring(annotation.desc.lastIndexOf('/') + 1)) {
                        case "Inject;":
                        case "ModifyArgs;":
                            return Change.NOTHING;
                        case "ModifyArg;":
                        case "ModifyVariable;":
                        case "ModifyConstant;":
                        case "ModifyExpressionValue;":
                        case "ModifyReturnValue;":
                        case "ModifyReceiver;":
                            if (takes.length > 0 && takes[0].equals(result)) return Change.VALUE;
                            break;
                        case "WrapWithCondition;":
                            if (result.getSort() == Type.BOOLEAN) return Change.CONDITION;
                            break;
                        case "WrapOperation;":
                        case "WrapMethod;":
                            if (operation(takes) >= 0 && (node.version & 0xFFFF) >= V1_8) return Change.WRAPPER;
                            break;
                        case "Redirect;":
                            if (replacedCall(annotation, method) != null) return Change.REPLACEMENT;
                            break;
                        default:
                    }
                }
            }
            return null;
        }

        private int operation(Type[] takes) {
            for (int i = 0; i < takes.length; i++) {
                if (takes[i].getInternalName().equals(OPERATION)) return i;
            }
            return -1;
        }

        /** The call a redirect stands in for. Null when it is not certain which it is, or when making it could lead back here. */
        private MethodInsnNode replacedCall(AnnotationNode redirect, MethodNode handler) {
            Object at = MixinRewriter.value(redirect, "at");
            if (at instanceof List) at = ((List<?>) at).size() == 1 ? ((List<?>) at).get(0) : null;
            if (at == null || !"INVOKE".equals(MixinRewriter.value((AnnotationNode) at, "value"))) return null;
            java.util.regex.Matcher target = CALL.matcher(String.valueOf(MixinRewriter.value((AnnotationNode) at, "target")));
            ClassInfo owner = target.matches() ? wide.get(target.group(1)) : null;
            MemberInfo called = owner == null ? null : wide.method(owner.name, target.group(2), target.group(3));
            if (called == null || called.isPrivate() || called.name.startsWith("<")) return null;
            boolean isStatic = (called.access & ACC_STATIC) != 0;
            Type[] takes = arguments(handler.desc);
            Type[] needs = arguments(isStatic ? called.desc : "(L" + owner.name + ";" + called.desc.substring(1));
            if (needs.length > takes.length || !Type.getReturnType(handler.desc).equals(Type.getReturnType(called.desc))) return null;
            for (int i = 0; i < needs.length; i++) {
                if (!needs[i].equals(takes[i])) return null;
            }
            for (String changed : mixinTargets()) {
                if (!isStatic && wide.isKind(changed, owner.name)) return null; // it may be the call to what is above
            }
            return new MethodInsnNode(isStatic ? INVOKESTATIC : owner.isInterface() ? INVOKEINTERFACE : INVOKEVIRTUAL, owner.name, called.name, called.desc, owner.isInterface());
        }

        private List<String> mixinTargets() {
            List<String> targets = new ArrayList<>();
            for (List<AnnotationNode> annotations : java.util.Arrays.asList(node.visibleAnnotations, node.invisibleAnnotations)) {
                if (annotations == null) continue;
                for (AnnotationNode annotation : annotations) {
                    if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")) continue;
                    for (String key : new String[] {"value", "targets"}) {
                        Object value = MixinRewriter.value(annotation, key);
                        for (Object target : value instanceof List ? (List<?>) value : Collections.emptyList()) {
                            targets.add(target instanceof Type ? ((Type) target).getInternalName() : target.toString().replace('.', '/'));
                        }
                    }
                }
            }
            return targets;
        }

        /** Moves a method's body aside and puts a call to it in its place that survives a failure. */
        private void guard(MethodNode method, Change handler) {
            if ((method.access & (ACC_ABSTRACT | ACC_NATIVE)) != 0) return;
            boolean isStatic = (method.access & ACC_STATIC) != 0;
            Type result = Type.getReturnType(method.desc);
            Type[] takes = arguments(method.desc);
            MethodNode front = new MethodNode(method.access, method.name, method.desc, method.signature, method.exceptions.toArray(new String[0]));
            front.visibleAnnotations = method.visibleAnnotations;
            front.invisibleAnnotations = method.invisibleAnnotations;
            front.visibleParameterAnnotations = method.visibleParameterAnnotations;
            front.invisibleParameterAnnotations = method.invisibleParameterAnnotations;
            front.visibleAnnotableParameterCount = method.visibleAnnotableParameterCount;
            front.invisibleAnnotableParameterCount = method.invisibleAnnotableParameterCount;
            method.visibleAnnotations = method.invisibleAnnotations = null;
            method.visibleParameterAnnotations = method.invisibleParameterAnnotations = null;
            method.signature = null;
            method.name = Unique.prefix(modId, name) + "body$" + method.name;
            method.access = ACC_PRIVATE | ACC_SYNTHETIC | method.access & ACC_STATIC;
            front.visitCode();
            String where = name.replace('/', '.') + "." + front.name;
            int first = isStatic ? 0 : 1;
            int operation = handler == Change.WRAPPER ? operation(takes) : -1;
            // Everything a wrapper's front needs: the arguments, and what became of the game's call.
            Type[] locals = takes;
            int done = first;
            for (Type type : takes) done += type.getSize();
            int became = done;
            if (operation >= 0) {
                locals = java.util.Arrays.copyOf(takes, takes.length + 1);
                locals[takes.length] = Type.getType(OBJECTS);
                front.visitInsn(ICONST_3);
                front.visitTypeInsn(ANEWARRAY, "java/lang/Object");
                front.visitVarInsn(ASTORE, became);
            }
            MethodInsnNode replaced = handler == Change.REPLACEMENT ? replacedCall(redirect(front), front) : null;
            Runnable otherwise = () -> {
                MemberInfo parent = isStatic || itf || handler != null ? null : wide.method(newSuper, front.name, front.desc);
                if (parent != null && !parent.isAbstract() && !parent.isPrivate() && !parent.owner.isInterface()) {
                    pass(front, false, takes);
                    front.visitMethodInsn(INVOKESPECIAL, newSuper, front.name, front.desc, false);
                } else if (handler == Change.VALUE) {
                    front.visitVarInsn(takes[0].getOpcode(ILOAD), first);
                } else if (handler == Change.CONDITION) {
                    front.visitInsn(ICONST_1);
                } else if (handler == Change.WRAPPER) {
                    front.visitVarInsn(ALOAD, became);
                    front.visitVarInsn(ALOAD, local(takes, operation, first));
                    Shapes.pack(front, java.util.Arrays.copyOf(takes, operation), first);
                    front.visitMethodInsn(INVOKESTATIC, name, stillMake(), MAKE, itf);
                    if (result.getSort() == Type.VOID) front.visitInsn(POP);
                    else Shapes.unpack(front, result);
                } else if (replaced != null) {
                    boolean onNothing = replaced.getOpcode() == INVOKESTATIC;
                    Type[] needs = arguments(onNothing ? replaced.desc : "(L" + replaced.owner + ";" + replaced.desc.substring(1));
                    for (int i = 0; i < needs.length; i++) front.visitVarInsn(needs[i].getOpcode(ILOAD), local(takes, i, first));
                    front.visitMethodInsn(replaced.getOpcode(), replaced.owner, replaced.name, replaced.desc, replaced.itf);
                } else {
                    Shapes.empty(front, result);
                }
                front.visitInsn(result.getOpcode(IRETURN));
            };
            if (handler != null) {
                Label on = new Label();
                front.visitLdcInsn(where);
                front.visitMethodInsn(INVOKESTATIC, helper, "isOff", "(Ljava/lang/String;)Z", false);
                front.visitJumpInsn(IFEQ, on);
                otherwise.run();
                front.visitLabel(on);
                if ((node.version & 0xFFFF) >= V1_6) {
                    if (operation < 0) front.visitFrame(F_SAME, 0, null, 0, null);
                    else front.visitFrame(F_APPEND, 1, new Object[] {OBJECTS}, 0, null);
                }
            }
            Runnable check = operation < 0 ? null : () -> {
                front.visitInsn(DUP);
                front.visitVarInsn(ALOAD, became);
                front.visitMethodInsn(INVOKESTATIC, helper, "notOurs", "(Ljava/lang/Throwable;" + OBJECTS + ")V", false);
            };
            safely(front, node.version, isStatic ? null : name, locals, where, handler != null, check, () -> {
                if (!isStatic) front.visitVarInsn(ALOAD, 0);
                for (int i = 0; i < takes.length; i++) {
                    if (i == operation) front.visitVarInsn(ALOAD, became);
                    front.visitVarInsn(takes[i].getOpcode(ILOAD), local(takes, i, first));
                    if (i == operation) watched(front);
                }
                front.visitMethodInsn(isStatic ? INVOKESTATIC : INVOKESPECIAL, name, method.name, method.desc, itf);
                front.visitInsn(result.getOpcode(IRETURN));
            }, otherwise);
            front.visitMaxs(0, 0);
            node.methods.add(front);
        }

        private AnnotationNode redirect(MethodNode method) {
            for (List<AnnotationNode> annotations : java.util.Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
                if (annotations == null) continue;
                for (AnnotationNode annotation : annotations) {
                    if (annotation.desc.endsWith("/Redirect;")) return annotation;
                }
            }
            throw new IllegalStateException(method.name);
        }

        private int local(Type[] takes, int index, int first) {
            for (int i = 0; i < index; i++) first += takes[i].getSize();
            return first;
        }

        /** Turns the array and the game's call on the stack into the same call, which writes down what becomes of it. */
        private void watched(MethodVisitor mv) {
            String call = addWhole("the game's call", MAKE, on -> {
                Label start = new Label();
                Label end = new Label();
                on.visitTryCatchBlock(start, end, end, "java/lang/Throwable");
                on.visitLabel(start);
                on.visitVarInsn(ALOAD, 0);
                on.visitVarInsn(ALOAD, 1);
                on.visitVarInsn(ALOAD, 2);
                on.visitMethodInsn(INVOKEINTERFACE, OPERATION, "call", "(" + OBJECTS + ")Ljava/lang/Object;", true);
                on.visitMethodInsn(INVOKESTATIC, helper, "made", "(" + OBJECTS + "Ljava/lang/Object;)Ljava/lang/Object;", false);
                on.visitInsn(ARETURN);
                on.visitLabel(end);
                on.visitFrame(F_FULL, 3, new Object[] {OBJECTS, OPERATION, OBJECTS}, 1, new Object[] {"java/lang/Throwable"});
                on.visitVarInsn(ALOAD, 0);
                on.visitMethodInsn(INVOKESTATIC, helper, "notMade", "(Ljava/lang/Throwable;" + OBJECTS + ")Ljava/lang/RuntimeException;", false);
                on.visitInsn(ATHROW);
            });
            Type shape = Type.getMethodType("(" + OBJECTS + ")Ljava/lang/Object;");
            mv.visitInvokeDynamicInsn("call", "(" + OBJECTS + "L" + OPERATION + ";)L" + OPERATION + ";",
                    new Handle(H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory", "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                            + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false),
                    shape, new Handle(H_INVOKESTATIC, name, call, MAKE, itf), shape);
        }

        /** A method that makes the game's call, or gives what it gave when it was made already. */
        private String stillMake() {
            return addWhole("the game's call after all", MAKE, on -> {
                Label not = new Label();
                on.visitVarInsn(ALOAD, 0);
                on.visitMethodInsn(INVOKESTATIC, helper, "wasMade", "(" + OBJECTS + ")Z", false);
                on.visitJumpInsn(IFEQ, not);
                on.visitVarInsn(ALOAD, 0);
                on.visitInsn(ICONST_0);
                on.visitInsn(AALOAD);
                on.visitInsn(ARETURN);
                on.visitLabel(not);
                on.visitFrame(F_SAME, 0, null, 0, null);
                on.visitVarInsn(ALOAD, 1);
                on.visitVarInsn(ALOAD, 2);
                on.visitMethodInsn(INVOKEINTERFACE, OPERATION, "call", "(" + OBJECTS + ")Ljava/lang/Object;", true);
                on.visitInsn(ARETURN);
            });
        }

        private void pass(MethodVisitor mv, boolean isStatic, Type[] takes) {
            int local = 0;
            if (!isStatic) mv.visitVarInsn(ALOAD, local++);
            for (Type type : takes) {
                mv.visitVarInsn(type.getOpcode(ILOAD), local);
                local += type.getSize();
            }
        }

        /** Adds a private static method once per key and returns its name. */
        private String add(String key, String desc, java.util.function.Consumer<MethodVisitor> body) {
            return add(key, desc, null, body);
        }

        /** @param risk what is being tried, when it may well fail and should then do nothing, or null */
        private String add(String key, String desc, String risk, java.util.function.Consumer<MethodVisitor> body) {
            Type result = Type.getReturnType(desc);
            return addWhole(key, desc, mv -> {
                Runnable attempt = () -> {
                    body.accept(mv);
                    mv.visitInsn(result.getOpcode(IRETURN));
                };
                if (risk == null) {
                    attempt.run();
                    return;
                }
                safely(mv, node.version, null, arguments(desc), risk, false, null, attempt, () -> {
                    Shapes.empty(mv, result);
                    mv.visitInsn(result.getOpcode(IRETURN));
                });
            });
        }

        /** The same for a body that returns by itself. */
        private String addWhole(String key, String desc, java.util.function.Consumer<MethodVisitor> body) {
            String known = added.get(key);
            if (known != null) return known;
            String method = Unique.prefix(modId, name) + added.size();
            added.put(key, method);
            MethodVisitor mv = cv.visitMethod(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, method, desc, null, null);
            mv.visitCode();
            body.accept(mv);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            return method;
        }

        private void open(MemberInfo member) {
            if (own.contains(member.owner.name) || GameIndex.isJavas(member.owner.name)) return;
            boolean reachable = member.isPublic() || (member.access & ACC_PROTECTED) != 0 && wide.isKind(newSuper == null ? name : newSuper, member.owner.name);
            boolean replaced = member.isFinal() && declared.contains(member.name + member.desc);
            if (!reachable || replaced) {
                open.add(member.owner.name + "." + member.name + (member.desc.startsWith("(") ? member.desc : ""));
            }
            openClass(member.owner);
        }

        private void openClass(ClassInfo info) {
            if (info != null && (info.access & ACC_PUBLIC) == 0 && !own.contains(info.name) && !standIns.isStandIn(info.name)
                    && !GameIndex.isJavas(info.name)) {
                open.add(info.name);
            }
        }

        /** @param above whether it is the class above that is asked. Without an answer from there the game may still have one. */
        private Call missing(boolean isStatic, boolean above, String self, String owner, String method, String desc, String newDesc) {
            notes.add(Notes.Kind.CALL, owner + "." + method + desc);
            notes.lost();
            String full = isStatic ? newDesc : "(L" + self + ";" + newDesc.substring(1);
            String key = (above ? "gone above " : "gone ") + owner + "." + method + full;
            String added = add(key, full, mv -> {
                mv.visitLdcInsn(modId);
                mv.visitLdcInsn(owner.replace('/', '.') + "." + method);
                mv.visitMethodInsn(INVOKESTATIC, helper, "missing", "(Ljava/lang/String;Ljava/lang/String;)V", false);
                Type result = Type.getReturnType(newDesc);
                if (above && result.getSort() >= Type.ARRAY) mv.visitInsn(ACONST_NULL);
                else shapes.instead(mv, result);
            });
            return new Call(INVOKESTATIC, name, added, full, itf, false);
        }

        private boolean isMixin() {
            for (AnnotationNode a : node.invisibleAnnotations == null ? Collections.<AnnotationNode>emptyList() : node.invisibleAnnotations) {
                if (a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")) return true;
            }
            return false;
        }

        /** What a method of the class above is called now, when the rules know. */
        private MemberInfo above(String there, String from, String method, String desc) {
            for (Rules.Use use : rules == null ? Collections.<Rules.Use>emptyList() : rules.method(from, method, desc)) {
                if (use.kind != Rules.Use.Kind.METHOD || !use.then.isEmpty() || !wide.isKind(there, use.owner)) continue;
                MemberInfo now = wide.method(there, use.name, use.desc);
                if (now != null && !now.isStatic() && !now.isAbstract()) return now;
            }
            return null;
        }

        /** The mod's own interface that a class of the game gets this method from, or null. */
        private String given(String owner, String member) {
            if (mixedIn.interfaces().isEmpty()) return null;
            for (ClassInfo above : before.lineage(owner)) {
                if (above.methods.containsKey(member)) return above.isInterface() && own.contains(above.name) ? above.name : null;
            }
            return null;
        }

        /** A call to something a mixin adds to a class of the game. */
        private Call onAdded(int opcode, String there, String method, String desc, boolean isInterface) {
            ClassInfo info = wide.get(there);
            boolean nowInterface = info == null ? isInterface : info.isInterface();
            boolean direct = opcode == INVOKESTATIC || opcode == INVOKESPECIAL;
            return new Call(direct ? opcode : nowInterface ? INVOKEINTERFACE : INVOKEVIRTUAL, there, method, desc, nowInterface, false);
        }

        /** Where a call goes now. What comes back takes and gives exactly what the original did. */
        private Call resolve(int opcode, String owner, String method, String desc, boolean isInterface) {
            String newDesc = mapMethodDesc(desc);
            if (owner.charAt(0) == '[' || GameIndex.isJavas(owner)) {
                return new Call(opcode, owner.charAt(0) == '[' ? mapType(owner) : owner, method, newDesc, isInterface, false);
            }
            String mine = inside(owner, method + desc, true);
            if (mine != null) return new Call(opcode, owner, mapMethodName(mine, method, desc), newDesc, isInterface, false);
            boolean isStatic = opcode == INVOKESTATIC;
            String there = opcode == INVOKESPECIAL && owner.equals(superName) ? newSuper : map(owner);
            String given = given(owner, method + desc);
            if (given != null) return onAdded(opcode, there, mapMethodName(given, method, desc), newDesc, isInterface);
            String from = outside(owner, method + desc, true);
            if (GameIndex.isJavas(from)) return new Call(opcode, there, method, newDesc, isInterface, false);
            notes.used();
            map(from);
            if (opcode != INVOKESPECIAL && rules != null && rules.isAlways(from, method, desc)) {
                Call instead = instead(isStatic, there, from, method, desc, newDesc);
                if (instead != null) return instead;
            }
            if (standIns.covers(from)) {
                Call instead = opcode == INVOKESPECIAL ? null : instead(isStatic, there, from, method, desc, newDesc);
                if (instead != null) return instead;
                notes.lost();
                standIns.usedMethod(from, isStatic, isInterface, method, newDesc);
                return new Call(opcode, there, method, newDesc, isInterface, false);
            }
            Target target = method(from, method, desc);
            MemberInfo found = target == null ? null : wide.method(there, target.name, newDesc);
            if (found == null || found.isStatic() != isStatic) {
                Call instead = opcode == INVOKESPECIAL ? null : instead(isStatic, there, from, method, desc, newDesc);
                if (instead != null) return instead;
            }
            if (found == null && !isStatic && before.method(owner, method, desc) == null) {
                // The old game did not have it either, so another mod adds it.
                if (wide.method(there, method, newDesc) != null || !wide.isComplete(there)) return onAdded(opcode, there, method, newDesc, isInterface);
            }
            if (found == null && opcode == INVOKESPECIAL) {
                MemberInfo renamed = above(there, from, method, desc);
                if (renamed != null) {
                    target = new Target(renamed.owner.name, renamed.name, renamed.desc);
                    found = renamed;
                }
            }
            // A mixin's own type is gone once it is part of the game.
            String self = opcode != INVOKESPECIAL ? there : isMixin() ? OBJECT : name;
            boolean special = opcode == INVOKESPECIAL;
            if (target == null) return missing(isStatic, special, self, from, method, desc, newDesc);
            if (found == null && !target.desc.equals(newDesc)) found = wide.method(there, target.name, target.desc);
            if (found == null) {
                if (!wide.isComplete(there)) return new Call(opcode, there, target.name, newDesc, isInterface, false);
                found = onlyOneNamed(there, target.name, isStatic, newDesc);
            }
            if (found == null || isStatic && !found.isStatic() || special && found.isAbstract()) {
                return missing(isStatic, special, self, from, method, desc, newDesc);
            }
            open(found);
            ClassInfo info = wide.get(there);
            openClass(info);
            boolean nowInterface = info != null && info.isInterface();
            int fitting = found.isStatic() ? INVOKESTATIC : special ? INVOKESPECIAL : nowInterface ? INVOKEINTERFACE : INVOKEVIRTUAL;
            if (found.isStatic() && nowInterface && (node.version & 0xFFFF) <= NEWEST_CLASS_WITHOUT_STATIC_INTERFACE_METHODS) node.version = V1_8;
            boolean guarded = rules != null && !special && rules.isGuarded(from, method, desc);
            if (found.desc.equals(newDesc) && found.isStatic() == isStatic) {
                if (!guarded) return new Call(fitting, there, found.name, newDesc, nowInterface, false);
            } else {
                notes.add(Notes.Kind.FITTED, from + "." + method + desc);
            }
            String full = isStatic ? newDesc : "(L" + (special ? name : there) + ";" + newDesc.substring(1);
            MemberInfo to = found;
            String risk = guarded || shapes.leavesHoles(arguments(newDesc), arguments(found.desc)) ? from.replace('/', '.') + "." + method : null;
            String added = add(fitting + there + "." + found + " " + full, full, risk, mv -> {
                if (!to.isStatic()) mv.visitVarInsn(ALOAD, 0);
                shapes.push(mv, arguments(newDesc), isStatic ? 0 : 1, arguments(to.desc));
                mv.visitMethodInsn(fitting, there, to.name, to.desc, nowInterface);
                shapes.convert(mv, Type.getReturnType(to.desc), Type.getReturnType(newDesc));
            });
            return new Call(INVOKESTATIC, name, added, full, itf, false);
        }

        /** What a rule says to use for a method that is gone, or null. */
        private Call instead(boolean isStatic, String there, String from, String method, String desc, String newDesc) {
            if (rules == null) return null;
            String full = isStatic ? newDesc : "(L" + there + ";" + newDesc.substring(1);
            Rules.Use use = best(rules.method(from, method, desc), arguments(full));
            if (use == null) return null;
            String added = add("rule " + from + "." + method + full, full, mv -> write(mv, use, arguments(full), Type.getReturnType(full)));
            return new Call(INVOKESTATIC, name, added, full, itf, false);
        }

        private Rules.Use best(List<Rules.Use> uses, Type[] have) {
            Rules.Use best = null;
            int fewest = Integer.MAX_VALUE;
            for (Rules.Use use : uses) {
                int empty = 0;
                Type[] need = needed(use);
                for (int from : shapes.match(have, need)) empty += from < 0 ? 1 : 0;
                int unused = have.length - need.length;
                for (Rules.Use next : use.then) {
                    Type[] more = next.kind == Rules.Use.Kind.FIELD ? new Type[0] : arguments(shapes.at(next.desc));
                    for (int from : shapes.match(have, more)) empty += from < 0 ? 1 : 0;
                    unused -= more.length;
                }
                unused = Math.max(0, unused);
                if (empty * 10 + unused < fewest) {
                    best = use;
                    fewest = empty * 10 + unused;
                }
            }
            return best;
        }

        private Type[] needed(Rules.Use use) {
            return shapes.needed(use);
        }

        private void write(MethodVisitor mv, Rules.Use use, Type[] have, Type result) {
            shapes.write(mv, use, have, result, this::open);
        }

        private void open(Rules.Use use) {
            if (use.owner.startsWith(Shims.PLACE)) return;
            ClassInfo owner = wide.get(use.owner);
            openClass(owner);
            MemberInfo there = owner == null ? null : use.kind == Rules.Use.Kind.FIELD ? owner.fields.get(use.name) : owner.methods.get(use.name + use.desc);
            if (there != null) open(there);
            if (owner != null && owner.isInterface() && use.member.isStatic() && (node.version & 0xFFFF) <= NEWEST_CLASS_WITHOUT_STATIC_INTERFACE_METHODS) node.version = V1_8;
        }

        /** The method of that name that takes the same and gives something else, or else the only one there is. */
        private MemberInfo onlyOneNamed(String owner, String method, boolean isStatic, String desc) {
            String takes = desc.substring(0, desc.indexOf(')') + 1);
            for (ClassInfo above : wide.lineage(owner)) {
                for (MemberInfo candidate : above.methodsNamed(method)) {
                    if (candidate.isStatic() == isStatic && candidate.desc.startsWith(takes)) return candidate;
                }
            }
            MemberInfo only = null;
            for (ClassInfo above : wide.lineage(owner)) {
                for (MemberInfo candidate : above.methodsNamed(method)) {
                    if (candidate.isStatic() != isStatic) continue;
                    if (only != null && !only.desc.equals(candidate.desc)) return null;
                    if (only == null) only = candidate;
                }
            }
            return only;
        }

        /** A call to {@code new}. */
        private Call resolveNew(String owner, String desc) {
            String newDesc = mapMethodDesc(desc);
            if (own.contains(owner) || GameIndex.isJavas(owner)) return new Call(INVOKESPECIAL, owner, "<init>", newDesc, false, false);
            notes.used();
            String there = map(owner);
            String made = newDesc.substring(0, newDesc.indexOf(')') + 1) + "L" + there + ";";
            MemberInfo same = wide.get(there) == null ? null : wide.get(there).methods.get("<init>" + newDesc);
            Rules.Use use = rules == null || same != null && same.isPublic() ? null : best(rules.method(owner, "<init>", desc), arguments(newDesc));
            if (use != null) {
                String added = add("rule new " + owner + made, made, mv -> write(mv, use, arguments(made), Type.getReturnType(made)));
                return new Call(INVOKESTATIC, name, added, made, itf, true);
            }
            if (standIns.covers(owner)) {
                notes.lost();
                standIns.usedMethod(owner, false, false, "<init>", newDesc);
                ClassInfo outline = wide.get(there);
                if (outline == null || !outline.isAbstract()) return new Call(INVOKESPECIAL, there, "<init>", newDesc, false, false);
            }
            ClassInfo info = wide.get(there);
            if (info == null) return new Call(INVOKESPECIAL, there, "<init>", newDesc, false, false);
            MemberInfo found = constructor(info, owner, desc, newDesc);
            if (found == null || info.isInterface() || info.isAbstract()) {
                Call gone = missing(true, false, there, owner, "<init>", desc, made);
                return new Call(INVOKESTATIC, gone.owner, gone.name, gone.desc, gone.itf, true);
            }
            openClass(info);
            open(found);
            if (found.desc.equals(newDesc)) return new Call(INVOKESPECIAL, there, "<init>", newDesc, false, false);
            notes.add(Notes.Kind.FITTED, owner + ".<init>" + desc);
            String risk = shapes.leavesHoles(arguments(newDesc), arguments(found.desc)) ? "new " + owner.replace('/', '.') : null;
            String added = add("new " + found + " " + made, made, risk, mv -> {
                mv.visitTypeInsn(NEW, there);
                mv.visitInsn(DUP);
                shapes.push(mv, arguments(newDesc), 0, arguments(found.desc));
                mv.visitMethodInsn(INVOKESPECIAL, there, "<init>", found.desc, false);
            });
            return new Call(INVOKESTATIC, name, added, made, itf, true);
        }

        private MemberInfo constructor(ClassInfo info, String owner, String desc, String newDesc) {
            MemberInfo found = info.methods.get("<init>" + newDesc);
            if (found != null) return found;
            Target target = names.method(owner, "<init>", desc);
            if (target != null && (found = info.methods.get("<init>" + target.desc)) != null) return found;
            found = shapes.closestConstructor(info, arguments(newDesc));
            if (found == null) return null;
            int used = 0;
            for (int from : shapes.match(arguments(newDesc), arguments(found.desc))) used += from >= 0 ? 1 : 0;
            // One that has no use for anything the mod hands it is another constructor altogether.
            return used == 0 && arguments(newDesc).length > 0 && arguments(found.desc).length > 0 ? null : found;
        }

        private Handle handle(Handle handle) {
            int tag = handle.getTag();
            if (tag <= H_PUTSTATIC) return (Handle) mapValue(handle);
            Call call;
            if (tag == H_NEWINVOKESPECIAL) {
                call = resolveNew(handle.getOwner(), handle.getDesc());
                if (!call.makes) return new Handle(H_NEWINVOKESPECIAL, call.owner, "<init>", call.desc, false);
            } else {
                int opcode = tag == H_INVOKESTATIC ? INVOKESTATIC : tag == H_INVOKESPECIAL ? INVOKESPECIAL
                        : tag == H_INVOKEINTERFACE ? INVOKEINTERFACE : INVOKEVIRTUAL;
                call = resolve(opcode, handle.getOwner(), handle.getName(), handle.getDesc(), handle.isInterface());
            }
            int newTag = call.opcode == INVOKESTATIC ? H_INVOKESTATIC : call.opcode == INVOKESPECIAL ? H_INVOKESPECIAL
                    : call.opcode == INVOKEINTERFACE ? H_INVOKEINTERFACE : H_INVOKEVIRTUAL;
            return new Handle(newTag, call.owner, call.name, call.desc, call.itf);
        }

        /** Rewrites one method. */
        private final class Body extends MethodRemapper {
            private final boolean isConstructor;
            /** Objects made with {@code new} whose constructor has not run yet, by class. */
            private final Map<String, Integer> unfinished = new HashMap<>();

            Body(MethodVisitor next, String method) {
                super(ASM9, next, ClassRewriter.this);
                this.isConstructor = method.equals("<init>");
            }

            @Override
            public void visitTypeInsn(int opcode, String type) {
                if (opcode == NEW) {
                    unfinished.merge(type, 1, Integer::sum);
                    ClassInfo info = own.contains(type) ? null : wide.get(map(type));
                    if (info != null && (info.isInterface() || info.isAbstract())) {
                        mv.visitTypeInsn(NEW, OBJECT); // cannot be made any more, see resolveNew
                        return;
                    }
                    openClass(info);
                }
                super.visitTypeInsn(opcode, type);
            }

            @Override
            public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean isInterface) {
                if (!method.equals("<init>")) {
                    emit(resolve(opcode, owner, method, desc, isInterface));
                    return;
                }
                boolean parentCall = isConstructor && unfinished.getOrDefault(owner, 0) == 0 && (owner.equals(superName) || owner.equals(name));
                if (parentCall) {
                    parent(owner, desc);
                    return;
                }
                unfinished.merge(owner, -1, Integer::sum);
                Call call = resolveNew(owner, desc);
                emit(call);
                if (call.makes) {
                    // Two unfinished objects lie under the finished one. Take them away.
                    mv.visitInsn(SWAP);
                    mv.visitInsn(POP);
                    mv.visitInsn(SWAP);
                    mv.visitInsn(POP);
                }
            }

            private void emit(Call call) {
                mv.visitMethodInsn(call.opcode, call.owner, call.name, call.desc, call.itf);
            }

            /** {@code this(...)} or {@code super(...)}. The arguments are already on the stack, above an unfinished {@code this}. */
            private void parent(String owner, String desc) {
                String newDesc = mapMethodDesc(desc);
                String there = own.contains(owner) ? owner : newSuper;
                if (standIns.covers(owner)) standIns.usedMethod(owner, false, false, "<init>", newDesc);
                ClassInfo info = own.contains(owner) || standIns.covers(owner) ? null : wide.get(there);
                MemberInfo found = info == null ? null : constructor(info, owner, desc, newDesc);
                if (info != null && found == null) found = shapes.closestConstructor(info, arguments(newDesc));
                if (found == null || found.desc.equals(newDesc)) {
                    if (found != null) open(found);
                    mv.visitMethodInsn(INVOKESPECIAL, there, "<init>", newDesc, false);
                    return;
                }
                open(found);
                notes.add(Notes.Kind.FITTED, owner + ".<init>" + desc);
                Type[] have = arguments(newDesc);
                Type[] need = arguments(found.desc);
                String packDesc = newDesc.substring(0, newDesc.indexOf(')') + 1) + "[Ljava/lang/Object;";
                String pack = add("pack " + packDesc, packDesc, m -> Shapes.pack(m, have));
                mv.visitMethodInsn(INVOKESTATIC, name, pack, packDesc, itf);
                int[] from = shapes.match(have, need);
                for (int n = 0; n < need.length; n++) {
                    if (from[n] < 0) {
                        Shapes.empty(mv, need[n]);
                    } else {
                        mv.visitInsn(DUP);
                        mv.visitIntInsn(SIPUSH, from[n]);
                        mv.visitInsn(AALOAD);
                        Shapes.unpack(mv, have[from[n]]);
                        shapes.convert(mv, have[from[n]], need[n]);
                    }
                    // Keep the packed arguments on top.
                    if (need[n].getSize() == 2) {
                        mv.visitInsn(DUP2_X1);
                        mv.visitInsn(POP2);
                    } else {
                        mv.visitInsn(SWAP);
                    }
                }
                mv.visitInsn(POP);
                mv.visitMethodInsn(INVOKESPECIAL, there, "<init>", found.desc, false);
            }

            @Override
            public void visitFieldInsn(int opcode, String owner, String field, String desc) {
                boolean isStatic = opcode == GETSTATIC || opcode == PUTSTATIC;
                boolean reads = opcode == GETSTATIC || opcode == GETFIELD;
                String type = mapDesc(desc);
                String mine = GameIndex.isJavas(owner) ? owner : inside(owner, field, false);
                if (mine != null) {
                    mv.visitFieldInsn(opcode, owner, mapFieldName(mine, field, desc), type);
                    return;
                }
                String from = outside(owner, field, false);
                String there = map(owner);
                notes.used();
                map(from);
                if (standIns.covers(from) && (rules == null || !reads || rules.field(from, field, desc).isEmpty())) {
                    notes.lost();
                    if (opcode == GETSTATIC && shapes.canMake(Type.getType(type))) {
                        shapes.instead(mv, Type.getType(type));
                        return;
                    }
                    standIns.usedField(from, isStatic, field, type);
                    mv.visitFieldInsn(opcode, there, field, type);
                    return;
                }
                Target target = names.field(from, field, desc);
                if ((target == null || rules != null && rules.isForced(from)) && isReplaced(from)) target = new Target(map(from), field, type);
                MemberInfo found = null;
                if (target != null) {
                    for (ClassInfo above : wide.lineage(there)) {
                        found = above.fields.get(target.name);
                        if (found != null) break;
                    }
                    if (found == null && !wide.isComplete(there)) {
                        mv.visitFieldInsn(opcode, there, target.name, type);
                        return;
                    }
                }
                Type old = Type.getType(type);
                Type now = found == null ? null : Type.getType(found.desc);
                if (rules != null && reads && (found == null || !old.equals(now) || found.isStatic() != isStatic)) {
                    Type[] have = isStatic ? new Type[0] : new Type[] {Type.getObjectType(there)};
                    Rules.Use use = best(rules.field(from, field, desc), have);
                    if (use != null) {
                        String full = Type.getMethodDescriptor(old, have);
                        String added = add("rule " + from + "." + field + full, full, m -> write(m, use, have, old));
                        mv.visitMethodInsn(INVOKESTATIC, name, added, full, itf);
                        return;
                    }
                }
                if (found == null || found.isStatic() != isStatic || !reads && !shapes.converts(old, now)) {
                    notes.add(Notes.Kind.FIELD, from + "." + field);
                    notes.lost();
                    if (!reads) Shapes.drop(mv, old);
                    if (!isStatic) mv.visitInsn(POP);
                    if (reads) shapes.instead(mv, old);
                    return;
                }
                open(found);
                if (!reads && found.isFinal()) open.add(found.owner.name + "." + found.name);
                if (!reads) shapes.convert(mv, old, now);
                mv.visitFieldInsn(opcode, there, found.name, found.desc);
                if (reads) shapes.convert(mv, now, old);
            }

            @Override
            public void visitInvokeDynamicInsn(String method, String desc, Handle bootstrap, Object... arguments) {
                Object[] fixed = new Object[arguments.length];
                for (int i = 0; i < arguments.length; i++) {
                    fixed[i] = arguments[i] instanceof Handle ? handle((Handle) arguments[i]) : mapValue(arguments[i]);
                }
                String newDesc = mapMethodDesc(desc);
                String newName = method;
                Type made = Type.getReturnType(desc);
                if (bootstrap.getOwner().equals("java/lang/invoke/LambdaMetafactory") && made.getSort() == Type.OBJECT) {
                    newName = lambda(method, made.getInternalName(), ((Type) arguments[0]).getDescriptor(), newDesc, fixed);
                    Handle body = (Handle) fixed[1];
                    boolean outside = !GameIndex.isJavas(made.getInternalName()) && !own.contains(made.getInternalName());
                    if (outside && body.getOwner().equals(name) && body.getTag() != H_NEWINVOKESPECIAL) entered.add(body.getName() + body.getDesc());
                }
                mv.visitInvokeDynamicInsn(newName, newDesc, (Handle) mapValue(bootstrap), fixed);
            }

            /** Fits a lambda to the interface it is for. Returns the name of the interface's method. */
            private String lambda(String method, String itfOwner, String desc, String indyDesc, Object[] arguments) {
                if (GameIndex.isJavas(itfOwner)) return method;
                String newDesc = mapMethodDesc(desc);
                if (own.contains(itfOwner)) return mapMethodName(itfOwner, method, desc);
                String there = map(itfOwner);
                if (standIns.covers(itfOwner)) {
                    standIns.usedMethod(itfOwner, false, true, method, newDesc);
                    return method;
                }
                Target target = method(outside(itfOwner, method + desc, true), method, desc);
                MemberInfo found = target == null ? null : wide.method(there, target.name, newDesc);
                if (found == null && target != null) found = wide.method(there, target.name, target.desc);
                if (found == null || !found.isAbstract()) found = onlyAbstract(there);
                if (found == null) return target == null ? method : target.name;
                if (found.desc.equals(newDesc)) return found.name;
                notes.add(Notes.Kind.FITTED, itfOwner + "." + method + desc);
                Handle body = (Handle) arguments[1];
                Type[] captured = arguments(indyDesc);
                Type[] have = arguments(found.desc);
                Type[] erased = arguments(newDesc);
                Type exact = (Type) arguments[2];
                String bridgeDesc = Type.getMethodDescriptor(Type.getReturnType(found.desc), join(captured, have));
                String now = found.desc;
                String added = add("lambda " + body + indyDesc + now, bridgeDesc, m -> {
                    if (body.getTag() == H_NEWINVOKESPECIAL) {
                        m.visitTypeInsn(NEW, body.getOwner());
                        m.visitInsn(DUP);
                    }
                    int at = 0;
                    for (Type c : captured) {
                        m.visitVarInsn(c.getOpcode(ILOAD), at);
                        at += c.getSize();
                    }
                    int[] from = shapes.match(have, erased);
                    for (int n = 0; n < erased.length; n++) {
                        Type wanted = exact.getArgumentTypes()[n];
                        if (from[n] < 0) {
                            Shapes.empty(m, wanted);
                            continue;
                        }
                        int local = at;
                        for (int i = 0; i < from[n]; i++) local += have[i].getSize();
                        m.visitVarInsn(have[from[n]].getOpcode(ILOAD), local);
                        shapes.convert(m, have[from[n]], erased[n]);
                        shapes.convert(m, erased[n], wanted);
                    }
                    int tag = body.getTag();
                    int opcode = tag == H_INVOKESTATIC ? INVOKESTATIC : tag == H_INVOKEINTERFACE ? INVOKEINTERFACE
                            : tag == H_INVOKEVIRTUAL ? INVOKEVIRTUAL : INVOKESPECIAL;
                    m.visitMethodInsn(opcode, body.getOwner(), body.getName(), body.getDesc(), body.isInterface());
                    Type gives = tag == H_NEWINVOKESPECIAL ? Type.getObjectType(body.getOwner()) : Type.getReturnType(body.getDesc());
                    shapes.convert(m, gives, Type.getReturnType(now));
                });
                arguments[0] = Type.getMethodType(now);
                arguments[1] = new Handle(H_INVOKESTATIC, name, added, bridgeDesc, itf);
                arguments[2] = Type.getMethodType(now);
                return found.name;
            }

            private MemberInfo onlyAbstract(String owner) {
                MemberInfo only = null;
                for (ClassInfo above : wide.lineage(owner)) {
                    for (MemberInfo method : above.methods.values()) {
                        if (!method.isAbstract() || wide.get(OBJECT).methods.containsKey(method.name + method.desc)) continue;
                        MemberInfo filled = wide.method(owner, method.name, method.desc);
                        if (filled != null && !filled.isAbstract()) continue;
                        if (only != null && !(only.name + only.desc).equals(method.name + method.desc)) return null;
                        only = method;
                    }
                }
                return only;
            }

            /** Mods look classes up by name too, and members by the ids they had. */
            @Override
            public void visitLdcInsn(Object value) {
                if (value instanceof String && Evidence.isId((String) value)) {
                    String there = nameOf((String) value);
                    if (there != null) {
                        mv.visitLdcInsn(there);
                        return;
                    }
                }
                if (value instanceof String && ((String) value).matches("(?:net|com)[./](?:minecraft|mojang)[./][\\w./$]+")) {
                    String text = (String) value;
                    boolean dots = text.indexOf('/') < 0;
                    String there = names.cls(text.replace('.', '/'));
                    if (there != null) {
                        mv.visitLdcInsn(dots ? there.replace('/', '.') : there);
                        return;
                    }
                }
                super.visitLdcInsn(value);
            }
        }
    }

    /** Writes code so that a failure in it is noted and followed by something else. Both parts have to return. */

    /** @param first what to do with the error before anything else, or null */
    private void safely(MethodVisitor mv, int version, String self, Type[] locals, String what, boolean handler, Runnable first, Runnable attempt, Runnable otherwise) {
        Label start = new Label();
        Label end = new Label();
        mv.visitTryCatchBlock(start, end, end, "java/lang/Throwable");
        mv.visitLabel(start);
        attempt.run();
        mv.visitLabel(end);
        if ((version & 0xFFFF) >= V1_6) {
            List<Object> types = new ArrayList<>();
            if (self != null) types.add(self);
            for (Type type : locals) types.add(Shapes.frameType(type));
            mv.visitFrame(F_FULL, types.size(), types.toArray(), 1, new Object[] {"java/lang/Throwable"});
        }
        if (first != null) first.run();
        mv.visitLdcInsn(modId);
        mv.visitLdcInsn(what);
        mv.visitMethodInsn(INVOKESTATIC, helper, handler ? "handlerFailed" : "failed", "(Ljava/lang/Throwable;Ljava/lang/String;Ljava/lang/String;)V", false);
        otherwise.run();
    }

    private static Type[] join(Type[] one, Type[] other) {
        Type[] all = java.util.Arrays.copyOf(one, one.length + other.length);
        System.arraycopy(other, 0, all, one.length, other.length);
        return all;
    }

}
