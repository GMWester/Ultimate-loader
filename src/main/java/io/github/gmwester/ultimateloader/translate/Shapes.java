package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.MemberInfo;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/** Fits the arguments of one method onto another whose shape changed between versions. */
final class Shapes {
    private static final String NUMBERS = "BSCIJFD";

    private final GameIndex index;
    private final String helper;
    private Rules rules;
    /** Helpers the mod turned out to need. */
    final java.util.Set<String> shims = new java.util.TreeSet<>();

    /** @param helper what {@link io.github.gmwester.ultimateloader.runtime.Gone} is called inside the mod */
    Shapes(GameIndex index, String helper) {
        this.index = index;
        this.helper = helper;
    }

    void rules(Rules rules) {
        this.rules = rules;
    }

    private Rules.Use conversion(Type from, Type to) {
        if (rules == null || from.getSort() != Type.OBJECT || to.getSort() == Type.ARRAY || to.getSort() == Type.VOID) return null;
        return rules.conversion(from.getInternalName(), isPrimitive(to) ? to.getClassName() : to.getInternalName());
    }

    /** For each argument that is needed, which of those at hand supplies it, or -1. Their order is kept, unless there is just one that can be meant. */
    int[] match(Type[] have, Type[] need) {
        int[][] best = new int[have.length + 1][need.length + 1];
        for (int h = have.length - 1; h >= 0; h--) {
            for (int n = need.length - 1; n >= 0; n--) {
                int score = fit(have[h], need[n]);
                best[h][n] = Math.max(Math.max(best[h + 1][n], best[h][n + 1]), score == 0 ? 0 : score + best[h + 1][n + 1]);
            }
        }
        int[] from = new int[need.length];
        java.util.Arrays.fill(from, -1);
        int h = 0;
        int n = 0;
        while (h < have.length && n < need.length) {
            int score = fit(have[h], need[n]);
            if (score > 0 && best[h][n] == score + best[h + 1][n + 1]) from[n++] = h++;
            else if (best[h][n] == best[h + 1][n]) h++;
            else n++;
        }
        for (int i = 0; i < need.length; i++) {
            if (from[i] < 0 && !isPrimitive(need[i])) from[i] = onlyOther(have, need, from, i);
        }
        return from;
    }

    /** Something of just that type that nothing else is supplied with, if there is exactly one. Its place may have changed. */
    private static int onlyOther(Type[] have, Type[] need, int[] from, int wanted) {
        int found = -1;
        for (int i = 0; i < need.length; i++) {
            if (i != wanted && from[i] < 0 && need[i].equals(need[wanted])) return -1;
        }
        for (int h = 0; h < have.length; h++) {
            boolean used = false;
            for (int one : from) used |= one == h;
            if (used || !have[h].equals(need[wanted])) continue;
            if (found >= 0) return -1;
            found = h;
        }
        return found;
    }

    /** 0 when one cannot stand in for the other. */
    private int fit(Type have, Type need) {
        if (have.equals(need)) return 4;
        if (isPrimitive(have) != isPrimitive(need)) return conversion(have, need) != null ? 2 : 0;
        if (isPrimitive(have)) return NUMBERS.indexOf(have.getDescriptor()) >= 0 && NUMBERS.indexOf(need.getDescriptor()) >= 0 ? 1 : 0;
        if (have.getSort() == Type.ARRAY || need.getSort() == Type.ARRAY) return need.getDescriptor().equals("Ljava/lang/Object;") ? 1 : 0;
        if (need.getInternalName().equals("java/lang/Object")) return 1;
        if (index.isKind(have.getInternalName(), need.getInternalName())) return 3;
        return conversion(have, need) != null ? 2 : 0;
    }

    static boolean isPrimitive(Type type) {
        return type.getSort() < Type.ARRAY;
    }

    /** Whether a value of one type can be handed over as another, after {@link #convert}. */
    boolean converts(Type from, Type to) {
        if (from.equals(to) || to.getSort() == Type.VOID) return true;
        return fit(from, to) > 0;
    }

    /** Whether {@link io.github.gmwester.ultimateloader.runtime.Gone#as} knows a way between two types, though they are not related. */
    static boolean maybeAs(Type from, Type to) {
        String lists = "java/util/(?:List|Collection|ArrayList|Set|Optional)|com/google/common/collect/Immutable(?:List|Set)";
        boolean f = from.getSort() == Type.ARRAY || from.getSort() == Type.OBJECT && from.getInternalName().matches(lists);
        boolean t = to.getSort() == Type.ARRAY || to.getSort() == Type.OBJECT && to.getInternalName().matches("java/util/(?:List|Collection|Set|Optional)");
        return f && t || from.getSort() == Type.OBJECT && from.getInternalName().equals("java/util/Optional") || to.getSort() == Type.OBJECT && to.getInternalName().equals("java/util/Optional");
    }

    /** Turns the value on top of the stack into another type. What cannot be turned becomes the empty value. */
    void convert(MethodVisitor mv, Type from, Type to) {
        if (from.equals(to)) return;
        if (from.getSort() == Type.VOID) {
            empty(mv, to);
        } else if (to.getSort() == Type.VOID) {
            drop(mv, from);
        } else if (conversion(from, to) != null && fit(from, to) == 2) {
            Rules.Use use = conversion(from, to);
            Type last = from;
            if (use.isStatic()) {
                // The value goes to the last of the calls. What that one is called on is put below it.
                Rules.Use taker = use.then.isEmpty() ? use : use.then.get(use.then.size() - 1);
                if (use != taker) {
                    Type below = call(mv, use);
                    for (int i = 0; i < use.then.size() - 1; i++) below = call(mv, use.then.get(i));
                    mv.visitInsn(Opcodes.SWAP);
                }
                last = call(mv, taker);
            } else {
                last = call(mv, use);
                for (Rules.Use next : use.then) last = call(mv, next);
            }
            if (isPrimitive(to)) {
                if (isPrimitive(last)) convert(mv, last, to);
            } else if (!last.equals(to)) {
                mv.visitLdcInsn(to);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, helper, "as", "(Ljava/lang/Object;Ljava/lang/Class;)Ljava/lang/Object;", false);
                mv.visitTypeInsn(Opcodes.CHECKCAST, to.getInternalName());
            }
        } else if (isPrimitive(from) && isPrimitive(to) && fit(from, to) > 0) {
            number(mv, from, to);
        } else if (isPrimitive(from)) {
            box(mv, from);
            convert(mv, Type.getObjectType(wrapper(from)), to);
        } else if (isPrimitive(to)) {
            if (from.getInternalName().equals(wrapper(to))) {
                unpack(mv, to);
            } else {
                drop(mv, from);
                empty(mv, to);
            }
        } else if (fit(from, to) == 0) {
            // It may still be the right kind of object. If not, nothing is better than a crash.
            mv.visitLdcInsn(to);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, helper, "as", "(Ljava/lang/Object;Ljava/lang/Class;)Ljava/lang/Object;", false);
            mv.visitTypeInsn(Opcodes.CHECKCAST, to.getInternalName());
        } else if (!to.getDescriptor().equals("Ljava/lang/Object;")) {
            // Java would load both classes to see that this is fine, and one of them may be missing on this side.
            mv.visitTypeInsn(Opcodes.CHECKCAST, to.getInternalName());
        }
    }

    /** Where helpers go inside the mod. */
    String place() {
        return helper.substring(0, helper.lastIndexOf('/') + 1) + "shims/";
    }

    /** A name or type with helpers under the name they have inside the mod. */
    String at(String text) {
        for (int i = text.indexOf(Shims.PLACE); i >= 0; i = text.indexOf(Shims.PLACE, i + 1)) {
            int end = text.indexOf(';', i);
            shims.add(text.substring(i, end < 0 ? text.length() : end));
        }
        return text.replace(Shims.PLACE, place());
    }

    /** What is left when the whole chain is done. */
    Type result(Rules.Use use) {
        return Type.getType(at((use.then.isEmpty() ? use : use.then.get(use.then.size() - 1)).gives().getDescriptor()));
    }

    Type[] needed(Rules.Use use) {
        if (use.kind == Rules.Use.Kind.NOTHING || use.kind == Rules.Use.Kind.SELF) return new Type[0];
        Type self = Type.getObjectType(at(use.owner));
        if (use.kind == Rules.Use.Kind.FIELD) return use.member.isStatic() ? new Type[0] : new Type[] {self};
        Type[] takes = Type.getArgumentTypes(at(use.desc));
        if (use.isStatic()) return takes;
        Type[] all = new Type[takes.length + 1];
        all[0] = self;
        System.arraycopy(takes, 0, all, 1, takes.length);
        return all;
    }

    /** Writes a call to what a rule names, with the arguments found in local variables. */
    void write(MethodVisitor mv, Rules.Use use, Type[] have, Type result, java.util.function.Consumer<Rules.Use> opener) {
        if (use.kind == Rules.Use.Kind.NOTHING) {
            empty(mv, result);
            return;
        }
        if (use.kind == Rules.Use.Kind.SELF) {
            mv.visitVarInsn(have[0].getOpcode(Opcodes.ILOAD), 0);
            convert(mv, have[0], result);
            return;
        }
        opener.accept(use);
        if (use.kind == Rules.Use.Kind.NEW) {
            mv.visitTypeInsn(Opcodes.NEW, at(use.owner));
            mv.visitInsn(Opcodes.DUP);
        }
        push(mv, have, 0, needed(use));
        Type last = call(mv, use);
        for (Rules.Use next : use.then) {
            opener.accept(next);
            if (!next.member.isStatic()) convert(mv, last, Type.getObjectType(at(next.owner)));
            else drop(mv, last);
            if (next.kind != Rules.Use.Kind.FIELD) push(mv, have, 0, Type.getArgumentTypes(at(next.desc)));
            last = call(mv, next);
        }
        convert(mv, last, result);
    }

    /** Calls a method or reads a field with everything it needs on the stack already. Returns what is there afterwards. */
    Type call(MethodVisitor mv, Rules.Use use) {
        String name = at(use.owner);
        String desc = at(use.desc);
        ClassInfo owner = index.get(name);
        boolean itf = owner != null && owner.isInterface();
        if (use.kind == Rules.Use.Kind.FIELD) {
            mv.visitFieldInsn(use.member.isStatic() ? Opcodes.GETSTATIC : Opcodes.GETFIELD, name, use.name, desc);
        } else if (use.kind == Rules.Use.Kind.NEW) {
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, name, "<init>", desc, false);
        } else {
            mv.visitMethodInsn(use.member.isStatic() ? Opcodes.INVOKESTATIC : itf ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL, name, use.name, desc, itf);
        }
        return Type.getType(at(use.gives().getDescriptor()));
    }

    private static void number(MethodVisitor mv, Type from, Type to) {
        char f = kind(from);
        char t = kind(to);
        if (f != t) {
            String all = "IL IF ID LI LF LD FI FL FD DI DL DF";
            int[] codes = {Opcodes.I2L, Opcodes.I2F, Opcodes.I2D, Opcodes.L2I, Opcodes.L2F, Opcodes.L2D, Opcodes.F2I, Opcodes.F2L,
                    Opcodes.F2D, Opcodes.D2I, Opcodes.D2L, Opcodes.D2F};
            mv.visitInsn(codes[all.indexOf("" + f + t) / 3]);
        }
        switch (to.getSort()) {
            case Type.BYTE: mv.visitInsn(Opcodes.I2B); break;
            case Type.SHORT: mv.visitInsn(Opcodes.I2S); break;
            case Type.CHAR: mv.visitInsn(Opcodes.I2C); break;
            default:
        }
    }

    private static char kind(Type type) {
        switch (type.getSort()) {
            case Type.LONG: return 'L';
            case Type.FLOAT: return 'F';
            case Type.DOUBLE: return 'D';
            default: return 'I';
        }
    }

    /** Java's own types that can be empty, and how an empty one is made. Code asks a list for its size sooner than it asks whether there is one. */
    private static final Map<String, String> EMPTY = new HashMap<>();

    static {
        for (String list : new String[] {"java/util/List", "java/util/Collection", "java/lang/Iterable", "java/util/ArrayList"}) EMPTY.put(list, "java/util/ArrayList");
        EMPTY.put("java/util/Set", "java/util/LinkedHashSet");
        EMPTY.put("java/util/Map", "java/util/LinkedHashMap");
        EMPTY.put("java/util/Optional", "java/util/Optional.empty");
        EMPTY.put("java/util/OptionalInt", "java/util/OptionalInt.empty");
        EMPTY.put("java/util/OptionalLong", "java/util/OptionalLong.empty");
        EMPTY.put("java/util/OptionalDouble", "java/util/OptionalDouble.empty");
        EMPTY.put("java/util/Iterator", "java/util/Collections.emptyIterator");
        EMPTY.put("java/util/stream/Stream", "java/util/stream/Stream.empty");
        for (String immutable : new String[] {"List", "Set", "Map"}) EMPTY.put("com/google/common/collect/Immutable" + immutable, "com/google/common/collect/Immutable" + immutable + ".of");
    }

    static void empty(MethodVisitor mv, Type type) {
        String made = type.getSort() == Type.OBJECT ? EMPTY.get(type.getInternalName()) : null;
        if (made != null) {
            int dot = made.indexOf('.');
            if (dot < 0) {
                mv.visitTypeInsn(Opcodes.NEW, made);
                mv.visitInsn(Opcodes.DUP);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, made, "<init>", "()V", false);
            } else {
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, made.substring(0, dot), made.substring(dot + 1), "()" + type.getDescriptor(), made.startsWith("java/util/stream/"));
            }
            return;
        }
        if (type.getSort() == Type.OBJECT && type.getInternalName().equals("java/util/concurrent/CompletableFuture")) {
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, type.getInternalName(), "completedFuture", "(Ljava/lang/Object;)Ljava/util/concurrent/CompletableFuture;", false);
            return;
        }
        switch (type.getSort()) {
            case Type.VOID: break;
            case Type.LONG: mv.visitInsn(Opcodes.LCONST_0); break;
            case Type.FLOAT: mv.visitInsn(Opcodes.FCONST_0); break;
            case Type.DOUBLE: mv.visitInsn(Opcodes.DCONST_0); break;
            case Type.ARRAY:
            case Type.OBJECT: mv.visitInsn(Opcodes.ACONST_NULL); break;
            default: mv.visitInsn(Opcodes.ICONST_0);
        }
    }

    /** What a call gives that does not exist. Unlike the game, which may take a null for a text or a number it can do without, mods use what they get. */
    static void nothing(MethodVisitor mv, Type type) {
        Type primitive = type.getSort() == Type.OBJECT ? unboxed(type) : null;
        if (primitive != null) {
            empty(mv, primitive);
            box(mv, primitive);
        } else if (type.getSort() == Type.OBJECT && type.getInternalName().equals("java/lang/String")) {
            mv.visitLdcInsn("");
        } else {
            empty(mv, type);
        }
    }

    private static String wrapper(Type primitive) {
        switch (primitive.getSort()) {
            case Type.BOOLEAN: return "java/lang/Boolean";
            case Type.CHAR: return "java/lang/Character";
            case Type.BYTE: return "java/lang/Byte";
            case Type.SHORT: return "java/lang/Short";
            case Type.LONG: return "java/lang/Long";
            case Type.FLOAT: return "java/lang/Float";
            case Type.DOUBLE: return "java/lang/Double";
            default: return "java/lang/Integer";
        }
    }

    /** The plain type behind one like Integer, or null. */
    private static Type unboxed(Type type) {
        for (Type plain : new Type[] {Type.INT_TYPE, Type.BOOLEAN_TYPE, Type.LONG_TYPE, Type.FLOAT_TYPE, Type.DOUBLE_TYPE, Type.BYTE_TYPE, Type.SHORT_TYPE, Type.CHAR_TYPE}) {
            if (wrapper(plain).equals(type.getInternalName())) return plain;
        }
        return null;
    }

    private static void box(MethodVisitor mv, Type type) {
        if (isPrimitive(type)) {
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, wrapper(type), "valueOf", "(" + type.getDescriptor() + ")L" + wrapper(type) + ";", false);
        }
    }

    /** Turns an object back into the type it was before {@link #pack}. */
    static void unpack(MethodVisitor mv, Type type) {
        mv.visitTypeInsn(Opcodes.CHECKCAST, isPrimitive(type) ? wrapper(type) : type.getInternalName());
        if (isPrimitive(type)) {
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, wrapper(type), type.getClassName() + "Value", "()" + type.getDescriptor(), false);
        }
    }

    /** Puts a static method's own arguments into an array and leaves that on the stack. */
    static void pack(MethodVisitor mv, Type[] arguments) {
        pack(mv, arguments, 0);
    }

    /** Puts what sits in local variables from {@code local} on into an array and leaves that on the stack. */
    static void pack(MethodVisitor mv, Type[] arguments, int local) {
        mv.visitIntInsn(Opcodes.SIPUSH, arguments.length);
        mv.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
        for (int i = 0; i < arguments.length; i++) {
            mv.visitInsn(Opcodes.DUP);
            mv.visitIntInsn(Opcodes.SIPUSH, i);
            mv.visitVarInsn(arguments[i].getOpcode(Opcodes.ILOAD), local);
            box(mv, arguments[i]);
            mv.visitInsn(Opcodes.AASTORE);
            local += arguments[i].getSize();
        }
    }

    static void drop(MethodVisitor mv, Type type) {
        if (type.getSize() > 0) mv.visitInsn(type.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
    }

    /** Pushes the arguments another method needs, from arguments that sit in local variables. */
    void push(MethodVisitor mv, Type[] have, int firstLocal, Type[] need) {
        int[] from = match(have, need);
        int[] local = new int[have.length];
        for (int i = 0, at = firstLocal; i < have.length; at += have[i++].getSize()) local[i] = at;
        for (int n = 0; n < need.length; n++) {
            if (from[n] < 0) {
                fill(mv, need[n]);
            } else {
                mv.visitVarInsn(have[from[n]].getOpcode(Opcodes.ILOAD), local[from[n]]);
                convert(mv, have[from[n]], need[n]);
            }
        }
    }

    /**
     * Calls the mod with less than the game gave, and keeps the rest at hand: what the mod calls in turn may want it.
     *
     * @param self the class of a method that is not static, or null
     * @param given sits in local variables from {@code first} on
     * @param used which of those the mod gets
     * @param leaves what the call leaves on the stack
     */
    void around(MethodVisitor mv, String self, int version, Type[] given, int[] used, int first, Type leaves, Runnable call) {
        boolean more = false;
        for (int i = 0; i < given.length; i++) {
            boolean kept = given[i].getSort() == Type.OBJECT;
            for (int from : used) kept &= from != i;
            more |= kept;
        }
        if (!more) {
            call.run();
            return;
        }
        Label start = new Label();
        Label end = new Label();
        Label after = new Label();
        mv.visitIntInsn(Opcodes.SIPUSH, given.length);
        mv.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
        for (int i = 0, local = first; i < given.length; local += given[i++].getSize()) {
            if (given[i].getSort() != Type.OBJECT) continue;
            mv.visitInsn(Opcodes.DUP);
            mv.visitIntInsn(Opcodes.SIPUSH, i);
            mv.visitVarInsn(Opcodes.ALOAD, local);
            mv.visitInsn(Opcodes.AASTORE);
        }
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, helper, "enter", "([Ljava/lang/Object;)V", false);
        mv.visitTryCatchBlock(start, end, end, null);
        mv.visitLabel(start);
        call.run();
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, helper, "leave", "()V", false);
        mv.visitJumpInsn(Opcodes.GOTO, after);
        mv.visitLabel(end);
        List<Object> locals = new ArrayList<>();
        if (self != null) locals.add(self);
        for (Type type : given) locals.add(frameType(type));
        boolean frames = (version & 0xFFFF) >= Opcodes.V1_6;
        if (frames) mv.visitFrame(Opcodes.F_FULL, locals.size(), locals.toArray(), 1, new Object[] {"java/lang/Throwable"});
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, helper, "leave", "()V", false);
        mv.visitInsn(Opcodes.ATHROW);
        mv.visitLabel(after);
        Object[] left = leaves.getSort() == Type.VOID ? new Object[0] : new Object[] {frameType(leaves)};
        if (frames) mv.visitFrame(Opcodes.F_FULL, locals.size(), locals.toArray(), left.length, left);
    }

    /** What a value is called where Java notes down the types of variables. */
    static Object frameType(Type type) {
        switch (type.getSort()) {
            case Type.LONG: return Opcodes.LONG;
            case Type.DOUBLE: return Opcodes.DOUBLE;
            case Type.FLOAT: return Opcodes.FLOAT;
            case Type.ARRAY:
            case Type.OBJECT: return type.getInternalName();
            default: return Opcodes.INTEGER;
        }
    }

    /** Whether one type can always be used as the other. */
    boolean isKind(Type one, Type other) {
        return one.equals(other) || one.getSort() == Type.OBJECT && other.getSort() == Type.OBJECT
                && (other.getInternalName().equals("java/lang/Object") || index.isKind(one.getInternalName(), other.getInternalName()));
    }

    /** What the helper is called inside the mod. */
    String helper() {
        return helper;
    }

    /** Something the mod does not give because it did not exist back then. */
    void fill(MethodVisitor mv, Type type) {
        if (type.getSort() != Type.OBJECT || helper.isEmpty() || GameIndex.isJavas(type.getInternalName())) {
            empty(mv, type);
            return;
        }
        mv.visitLdcInsn(type);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, helper, "around", "(Ljava/lang/Class;)Ljava/lang/Object;", false);
        Rules.Use otherwise = rules == null ? null : rules.otherwise(type.getInternalName());
        if (otherwise != null) {
            write(mv, otherwise, new Type[0], Type.getObjectType("java/lang/Object"), use -> { });
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, helper, "or", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false);
        }
        mv.visitTypeInsn(Opcodes.CHECKCAST, type.getInternalName());
    }

    /** Leaves something to go on with where a value is gone: what the rules say, or nothing. */
    void instead(MethodVisitor mv, Type type) {
        if (!canMake(type)) {
            nothing(mv, type);
            return;
        }
        write(mv, rules.otherwise(type.getInternalName()), new Type[0], type, use -> { });
    }

    /** Whether something can be given for a type where nobody has one. */
    boolean canMake(Type type) {
        return type.getSort() == Type.OBJECT && rules != null && rules.otherwise(type.getInternalName()) != null;
    }

    /** Whether an object that is needed would have to be left empty. */
    boolean leavesHoles(Type[] have, Type[] need) {
        int[] from = match(have, need);
        for (int n = 0; n < need.length; n++) {
            if (from[n] < 0 && !isPrimitive(need[n])) return true;
        }
        return false;
    }

    /** The constructor that makes the most of the arguments at hand and leaves the fewest to guess. Null when there is none. */
    MemberInfo closestConstructor(ClassInfo owner, Type[] have) {
        MemberInfo best = null;
        int bestScore = Integer.MIN_VALUE;
        if (owner == null) return null;
        for (MemberInfo candidate : owner.methodsNamed("<init>")) {
            Type[] need = Type.getArgumentTypes(candidate.desc);
            int score = -Math.abs(have.length - need.length) - (candidate.isPrivate() ? 2 : 0);
            for (int from : match(have, need)) score += from >= 0 ? 4 : -3;
            if (score > bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        return best;
    }
}
