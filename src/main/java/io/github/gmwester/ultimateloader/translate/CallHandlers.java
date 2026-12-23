package io.github.gmwester.ultimateloader.translate;

import static org.objectweb.asm.Opcodes.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Mixin handlers that stand in for a call in the game, or change what goes into it or comes out of it.
 * They take what that call takes. When it has another shape now, they get a front that has it too and
 * hands on what the mod knows about.
 */
final class CallHandlers {
    /** The call a handler belongs to, as the mod knows it and as it is now. Everything in the host's names. */
    static final class Call {
        final boolean isStatic;
        final String owner;
        final String before;
        final String now;

        Call(boolean isStatic, String owner, String before, String now) {
            this.isStatic = isStatic;
            this.owner = owner;
            this.before = before;
            this.now = now;
        }

        boolean sameShape(Call other) {
            return other != null && isStatic == other.isStatic && owner.equals(other.owner) && before.equals(other.before) && now.equals(other.now);
        }
    }

    private static final String SUGAR = "Lcom/llamalad7/mixinextras/sugar/";

    private final String modId;
    private final Shapes shapes;
    /** Classes the fronts need, by name. */
    private final Map<String, byte[]> made;

    CallHandlers(String modId, Shapes shapes, Map<String, byte[]> made) {
        this.modId = modId;
        this.shapes = shapes;
        this.made = made;
    }

    static String kind(AnnotationNode injector) {
        return injector.desc.substring(injector.desc.lastIndexOf('/') + 1, injector.desc.length() - 1);
    }

    /** Whether a handler of this kind only works when the call it names has a shape known to it. */
    static boolean isAboutCalls(AnnotationNode injector) {
        return kind(injector).matches("Redirect|WrapWithCondition|ModifyReceiver|WrapOperation|ModifyArgs?|ModifyExpressionValue");
    }

    /** Builds up what the front takes, and where each argument of the handler comes from. */
    private static final class Plan {
        final Type[] takes;
        final List<Type> now = new ArrayList<>();
        final int[] from;
        Type gives;

        Plan(Type[] takes) {
            this.takes = takes;
            this.from = new int[takes.length];
            Arrays.fill(from, -1);
        }

        /** The handler's next arguments are some of these. */
        void add(int first, int count, Type[] have, int[] used) {
            for (int i = 0; i < count; i++) from[first + i] = used[i] < 0 ? -1 : now.size() + used[i];
            now.addAll(Arrays.asList(have));
        }

        void same(int at) {
            from[at] = now.size();
            now.add(takes[at]);
        }

        boolean isAsBefore(Type gave) {
            if (!now.equals(Arrays.asList(takes)) || !gives.equals(gave)) return false;
            for (int i = 0; i < from.length; i++) {
                if (from[i] != i) return false;
            }
            return true;
        }
    }

    /**
     * Makes a handler fit. Returns false when something it relies on is no longer there.
     *
     * @param takes what the handler takes, in the host's names
     * @param gave what it gives back
     * @param call the call it belongs to, or null when that is not known or it belongs to something else
     * @param before what the method around it took and gave, or null
     * @param now what that method takes and gives now, or null
     */
    boolean fit(ClassNode node, MethodNode handler, AnnotationNode injector, Type[] takes, Type gave, Call call, String before, String now, List<MethodNode> added) {
        String kind = kind(injector);
        int sugar = sugar(handler, takes.length);
        boolean methodChanged = before != null && now != null && !before.equals(now);
        boolean callChanged = call != null && !call.before.equals(call.now);
        if (!methodChanged && !callChanged) return true;
        Type[] had = call == null ? null : Type.getArgumentTypes(call.before);
        Type[] have = call == null ? null : Type.getArgumentTypes(call.now);
        Plan plan = new Plan(takes);
        int own = 1; // how many of the handler's arguments belong to the call, before those of the method around it
        int operation = -1;
        switch (kind) {
            case "WrapMethod":
                if (before == null || now == null) return true;
                own = Type.getArgumentTypes(before).length + 1;
                operation = own - 1;
                if (sugar < own) return false;
                plan.add(0, own - 1, Type.getArgumentTypes(now), shapes.match(Type.getArgumentTypes(now), Type.getArgumentTypes(before)));
                plan.same(operation);
                plan.gives = Type.getReturnType(now);
                break;
            case "Redirect":
            case "WrapWithCondition":
            case "ModifyReceiver":
            case "WrapOperation":
                if (call == null) return true; // about a field or a new object, and those take nothing that could change
                boolean wraps = kind.equals("WrapOperation");
                int receiver = call.isStatic ? 0 : 1;
                own = receiver + had.length + (wraps ? 1 : 0);
                if (sugar < own) return false;
                if (receiver == 1) {
                    plan.from[0] = 0;
                    plan.now.add(Type.getObjectType(call.owner));
                }
                plan.add(receiver, had.length, have, shapes.match(have, had));
                if (wraps) plan.same(operation = own - 1);
                plan.gives = kind.equals("WrapWithCondition") ? Type.BOOLEAN_TYPE : kind.equals("ModifyReceiver") ? Type.getObjectType(call.owner) : Type.getReturnType(call.now);
                break;
            case "ModifyArg":
                if (call == null) return true;
                boolean all = had.length > 1 && sugar >= had.length && Arrays.equals(Arrays.copyOf(takes, had.length), had);
                int wanted = index(injector, gave, had);
                int[] used = shapes.match(have, had);
                if (wanted < 0 || used[wanted] < 0) return false;
                if (all) {
                    own = had.length;
                    plan.add(0, own, have, used);
                } else {
                    plan.from[0] = 0;
                    plan.now.add(have[used[wanted]]);
                }
                plan.gives = have[used[wanted]];
                MixinRewriter.set(injector, "index", used[wanted]);
                break;
            case "ModifyExpressionValue":
                plan.from[0] = 0;
                plan.now.add(call == null ? takes[0] : Type.getReturnType(call.now));
                plan.gives = plan.now.get(0);
                break;
            case "ModifyReturnValue":
                plan.from[0] = 0;
                plan.now.add(now == null ? takes[0] : Type.getReturnType(now));
                plan.gives = plan.now.get(0);
                break;
            case "ModifyArgs":
                if (callChanged) return false; // it counts the arguments itself
                plan.same(0);
                plan.gives = gave;
                break;
            default:
                if (takes.length == 0) return true;
                plan.same(0);
                plan.gives = gave;
        }
        if (sugar > own) {
            if (before == null || now == null) return !callChanged;
            Type[] around = Type.getArgumentTypes(before);
            if (sugar - own > around.length) return !callChanged && !methodChanged;
            Type[] aroundNow = Type.getArgumentTypes(now);
            plan.add(own, sugar - own, aroundNow, shapes.match(aroundNow, around));
        }
        for (int i = sugar; i < takes.length; i++) plan.same(i);
        if (plan.gives.getSort() == Type.VOID ? gave.getSort() != Type.VOID && !kind.equals("Redirect") : gave.getSort() == Type.VOID || !shapes.converts(gave, plan.gives)) return false;
        for (int i = 0; i < takes.length; i++) {
            if (plan.from[i] < 0 ? !Shapes.isPrimitive(takes[i]) : !shapes.converts(plan.now.get(plan.from[i]), takes[i])) return false;
            // What goes through the operation is handed on as it is.
            if (operation >= 0 && i < operation && plan.from[i] >= 0 && !Shapes.isPrimitive(takes[i]) && !shapes.isKind(takes[i], plan.now.get(plan.from[i]))) return false;
            if (operation >= 0 && i < operation && plan.from[i] >= 0 && Shapes.isPrimitive(takes[i]) && !takes[i].equals(plan.now.get(plan.from[i]))) return false;
        }
        if (operation >= 0 && callChanged) {
            // The mod gets the result of the original call from there as well.
            Type result = Type.getReturnType(call.now);
            Type known = Type.getReturnType(call.before);
            if (known.getSort() != Type.VOID && !(Shapes.isPrimitive(known) ? known.equals(result) : shapes.isKind(result, known))) return false;
        }
        if (plan.isAsBefore(gave)) return true;
        added.add(front(node, handler, plan, gave, operation, sugar));
        return true;
    }

    /** Which argument is changed. When the mod does not say, there is only one of that kind. */
    private static int index(AnnotationNode injector, Type kind, Type[] had) {
        Object written = MixinRewriter.value(injector, "index");
        if (written instanceof Integer && (Integer) written >= 0) return (Integer) written < had.length ? (Integer) written : -1;
        return Arrays.asList(had).indexOf(kind);
    }

    /** Where the arguments begin that MixinExtras fills in. */
    private static int sugar(MethodNode handler, int count) {
        for (List<AnnotationNode>[] all : Arrays.asList(handler.visibleParameterAnnotations, handler.invisibleParameterAnnotations)) {
            for (int i = 0; all != null && i < all.length; i++) {
                if (all[i] == null) continue;
                for (AnnotationNode mark : all[i]) {
                    if (mark.desc.startsWith(SUGAR)) count = Math.min(count, i);
                }
            }
        }
        return count;
    }

    private MethodNode front(ClassNode node, MethodNode handler, Plan plan, Type gave, int operation, int sugar) {
        Type[] now = plan.now.toArray(new Type[0]);
        boolean isStatic = (handler.access & ACC_STATIC) != 0;
        MethodNode front = new MethodNode(handler.access, handler.name, Type.getMethodDescriptor(plan.gives, now), null, null);
        front.visibleAnnotations = handler.visibleAnnotations;
        front.invisibleAnnotations = handler.invisibleAnnotations;
        front.visibleParameterAnnotations = moved(handler.visibleParameterAnnotations, sugar, plan);
        front.invisibleParameterAnnotations = moved(handler.invisibleParameterAnnotations, sugar, plan);
        handler.visibleAnnotations = null;
        handler.invisibleAnnotations = null;
        handler.visibleParameterAnnotations = null;
        handler.invisibleParameterAnnotations = null;
        handler.name = Unique.prefix(modId, node.name) + handler.name;
        handler.access = handler.access & ~(ACC_PUBLIC | ACC_PROTECTED) | ACC_PRIVATE;
        front.visitCode();
        int first = isStatic ? 0 : 1;
        int[] local = new int[now.length + 1];
        local[0] = first;
        for (int i = 0; i < now.length; i++) local[i + 1] = local[i] + now[i].getSize();
        shapes.around(front, isStatic ? null : node.name, node.version, now, plan.from, first, gave, () -> {
            if (!isStatic) front.visitVarInsn(ALOAD, 0);
            for (int i = 0; i < plan.takes.length; i++) {
                int from = plan.from[i];
                if (from < 0) {
                    Shapes.empty(front, plan.takes[i]);
                } else if (i == operation) {
                    wrap(front, plan, now, local, operation);
                } else {
                    front.visitVarInsn(now[from].getOpcode(ILOAD), local[from]);
                    shapes.convert(front, now[from], plan.takes[i]);
                }
            }
            front.visitMethodInsn(isStatic ? INVOKESTATIC : INVOKESPECIAL, node.name, handler.name, handler.desc, (node.access & ACC_INTERFACE) != 0);
        });
        shapes.convert(front, gave, plan.gives);
        front.visitInsn(plan.gives.getOpcode(IRETURN));
        front.visitMaxs(0, 0);
        return front;
    }

    @SuppressWarnings("unchecked")
    private static List<AnnotationNode>[] moved(List<AnnotationNode>[] marks, int sugar, Plan plan) {
        if (marks == null) return null;
        List<AnnotationNode>[] all = new List[plan.now.size()];
        for (int i = sugar; i < marks.length; i++) all[plan.from[i]] = marks[i];
        return all;
    }

    /** The mod hands the old arguments to the original call. They take their places among the new ones. */
    private void wrap(MethodVisitor mv, Plan plan, Type[] now, int[] local, int operation) {
        String type = plan.takes[operation].getInternalName();
        String wrapper = shapes.helper() + "Call" + Integer.toHexString(type.hashCode());
        made.computeIfAbsent(wrapper, name -> wrapper(name, type));
        StringBuilder places = new StringBuilder();
        for (int i = 0; i < operation; i++) places.append((char) ('0' + plan.from[i] + 1));
        mv.visitTypeInsn(NEW, wrapper);
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, local[plan.from[operation]]);
        Shapes.pack(mv, Arrays.copyOf(now, plan.from[operation]), local[0]);
        mv.visitLdcInsn(places.toString());
        mv.visitMethodInsn(INVOKESPECIAL, wrapper, "<init>", "(L" + type + ";[Ljava/lang/Object;Ljava/lang/String;)V", false);
    }

    private byte[] wrapper(String name, String type) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V1_8, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, name, null, "java/lang/Object", new String[] {type});
        String[][] fields = {{"original", "L" + type + ";"}, {"now", "[Ljava/lang/Object;"}, {"places", "Ljava/lang/String;"}};
        for (String[] field : fields) cw.visitField(ACC_PRIVATE | ACC_FINAL, field[0], field[1], null, null).visitEnd();
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "(L" + type + ";[Ljava/lang/Object;Ljava/lang/String;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        for (int i = 0; i < fields.length; i++) {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, i + 1);
            mv.visitFieldInsn(PUTFIELD, name, fields[i][0], fields[i][1]);
        }
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        mv = cw.visitMethod(ACC_PUBLIC | ACC_VARARGS, "call", "([Ljava/lang/Object;)Ljava/lang/Object;", null, null);
        mv.visitCode();
        for (int i = 0; i < 2; i++) {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, name, fields[i][0], fields[i][1]);
        }
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, name, fields[2][0], fields[2][1]);
        mv.visitMethodInsn(INVOKESTATIC, shapes.helper(), "placed", "([Ljava/lang/Object;[Ljava/lang/Object;Ljava/lang/String;)[Ljava/lang/Object;", false);
        mv.visitMethodInsn(INVOKEINTERFACE, type, "call", "([Ljava/lang/Object;)Ljava/lang/Object;", true);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
