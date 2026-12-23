package io.github.gmwester.ultimateloader.translate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.UnaryOperator;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;

/** The variables of a method in the game that a mod's handler asks for. */
final class Locals {
    static final String LOCAL = "com/llamalad7/mixinextras/sugar/Local";
    private static final String REFERENCES = "com/llamalad7/mixinextras/sugar/ref/Local";

    private Locals() {}

    /** Where the callback is among the arguments of a handler, or their number when there is none. */
    static int callback(Type[] takes) {
        int callback = 0;
        while (callback < takes.length && !takes[callback].getClassName().contains("CallbackInfo")) callback++;
        return callback;
    }

    static AnnotationNode mark(MethodNode handler, int argument, String desc) {
        for (List<AnnotationNode>[] marks : Arrays.asList(handler.visibleParameterAnnotations, handler.invisibleParameterAnnotations)) {
            if (marks == null || argument >= marks.length || marks[argument] == null) continue;
            for (AnnotationNode mark : marks[argument]) {
                if (desc == null || mark.desc.equals(desc)) return mark;
            }
        }
        return null;
    }

    /**
     * A handler may take all variables a method has at some point, as a list that has to match from the first to the last. This makes a
     * front that asks for each by itself, so that it does not matter what else is there, and only for those the handler looks at.
     * Returns the front, which has the handler's marks and name.
     */
    static MethodNode askOneByOne(MethodNode handler, String owner, boolean itf, String newName) {
        Type[] takes = Type.getArgumentTypes(handler.desc);
        int callback = callback(takes);
        for (int i = callback + 1; i < takes.length; i++) {
            if (mark(handler, i, null) != null) return null; // it says something about them already
        }
        List<Type> now = new ArrayList<>();
        List<AnnotationNode> marks = new ArrayList<>();
        for (int i = 0; i < takes.length; i++) {
            if (i > callback && !Places.uses(handler, i)) continue;
            now.add(takes[i]);
            if (i <= callback) {
                marks.add(null);
                continue;
            }
            int before = 0; // the variables of a method begin with its arguments
            for (int j = 0; j < i; j++) before += j != callback && takes[j].equals(takes[i]) ? 1 : 0;
            AnnotationNode mark = new AnnotationNode("L" + LOCAL + ";");
            MixinRewriter.set(mark, "ordinal", before);
            marks.add(mark);
        }
        MethodNode front = new MethodNode(handler.access, handler.name, Type.getMethodDescriptor(Type.VOID_TYPE, now.toArray(new Type[0])), null, null);
        front.visibleAnnotations = handler.visibleAnnotations;
        front.invisibleAnnotations = handler.invisibleAnnotations;
        @SuppressWarnings({"unchecked", "rawtypes"})
        List<AnnotationNode>[] all = new List[now.size()];
        for (int i = callback + 1; i < all.length; i++) all[i] = new ArrayList<>(java.util.Collections.singletonList(marks.get(i)));
        if (all.length > callback + 1) front.invisibleParameterAnnotations = all;
        handler.visibleAnnotations = null;
        handler.invisibleAnnotations = null;
        handler.name = newName;
        boolean isStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
        handler.access = handler.access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED) | Opcodes.ACC_PRIVATE;
        int local = isStatic ? 0 : 1;
        front.visitCode();
        if (!isStatic) front.visitVarInsn(Opcodes.ALOAD, 0);
        for (int i = 0; i < takes.length; i++) {
            if (i > callback && !Places.uses(handler, i)) {
                Shapes.empty(front, takes[i]);
                continue;
            }
            front.visitVarInsn(takes[i].getOpcode(Opcodes.ILOAD), local);
            local += takes[i].getSize();
        }
        front.visitMethodInsn(isStatic ? Opcodes.INVOKESTATIC : Opcodes.INVOKESPECIAL, owner, handler.name, handler.desc, itf);
        front.visitInsn(Opcodes.RETURN);
        front.visitMaxs(0, 0);
        return front;
    }

    /**
     * Finds the variables a handler asks for among those that are there now, and changes what it asks for accordingly.
     *
     * @param was those the mod knew, in new names, or null when that is not known
     * @param is those that are there
     * @param arguments how many of the first ones are the method's own arguments
     * @return null when all of them are there, or which one is not
     */
    static String find(MethodNode handler, List<Type> was, int wereArguments, List<Type> is, int arguments, UnaryOperator<String> names) {
        Type[] takes = Type.getArgumentTypes(handler.desc);
        int[] same = was == null ? null : align(was, is);
        for (int i = 0; i < takes.length; i++) {
            AnnotationNode mark = mark(handler, i, "L" + LOCAL + ";");
            if (mark == null || MixinRewriter.value(mark, "name") != null) continue;
            Type wanted = type(handler, takes, i);
            if (wanted == null) continue;
            wanted = Type.getType(names.apply(wanted.getDescriptor()));
            boolean own = Boolean.TRUE.equals(MixinRewriter.value(mark, "argsOnly"));
            List<Type> there = own ? is.subList(0, Math.min(arguments, is.size())) : is;
            Object index = MixinRewriter.value(mark, "index");
            if (index instanceof Integer && (Integer) index >= 0) continue; // it knows better
            Object ordinal = MixinRewriter.value(mark, "ordinal");
            boolean only = !(ordinal instanceof Integer) || (Integer) ordinal < 0;
            int number = only ? 0 : (Integer) ordinal;
            if (same != null) {
                int old = nth(own ? was.subList(0, Math.min(wereArguments, was.size())) : was, wanted, number);
                if (old >= 0 && same[old] >= 0 && same[old] < there.size()) number = count(there.subList(0, same[old]), wanted);
            }
            int all = count(there, wanted);
            if (number >= all) return wanted.getClassName() + " " + number + " among " + there;
            if (all > 1 || !only) MixinRewriter.set(mark, "ordinal", number);
        }
        return null;
    }

    private static int nth(List<Type> all, Type wanted, int number) {
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).equals(wanted) && number-- == 0) return i;
        }
        return -1;
    }

    private static int count(List<Type> all, Type wanted) {
        int count = 0;
        for (Type type : all) count += type.equals(wanted) ? 1 : 0;
        return count;
    }

    private static int[] align(List<Type> old, List<Type> now) {
        int[][] longest = new int[old.size() + 1][now.size() + 1];
        for (int i = old.size() - 1; i >= 0; i--) {
            for (int j = now.size() - 1; j >= 0; j--) {
                longest[i][j] = old.get(i).equals(now.get(j)) ? longest[i + 1][j + 1] + 1 : Math.max(longest[i + 1][j], longest[i][j + 1]);
            }
        }
        int[] same = new int[old.size()];
        Arrays.fill(same, -1);
        for (int i = 0, j = 0; i < old.size() && j < now.size(); ) {
            if (old.get(i).equals(now.get(j)) && longest[i][j] == longest[i + 1][j + 1] + 1) same[i++] = j++;
            else if (longest[i + 1][j] >= longest[i][j + 1]) i++;
            else j++;
        }
        return same;
    }

    /** The type of the variable an argument stands for. It may be wrapped so that the handler can change it. Null when that cannot be told. */
    private static Type type(MethodNode handler, Type[] takes, int argument) {
        String name = takes[argument].getSort() == Type.OBJECT ? takes[argument].getInternalName() : "";
        if (!name.startsWith(REFERENCES)) return takes[argument];
        switch (name.substring(REFERENCES.length())) {
            case "BooleanRef": return Type.BOOLEAN_TYPE;
            case "ByteRef": return Type.BYTE_TYPE;
            case "CharRef": return Type.CHAR_TYPE;
            case "ShortRef": return Type.SHORT_TYPE;
            case "IntRef": return Type.INT_TYPE;
            case "LongRef": return Type.LONG_TYPE;
            case "FloatRef": return Type.FLOAT_TYPE;
            case "DoubleRef": return Type.DOUBLE_TYPE;
            default:
        }
        if (handler.signature == null) return null;
        String[] found = new String[1];
        int[] at = {-1};
        new SignatureReader(handler.signature).accept(new SignatureVisitor(Opcodes.ASM9) {
            @Override
            public SignatureVisitor visitParameterType() {
                boolean this_ = ++at[0] == argument;
                return !this_ ? new SignatureVisitor(Opcodes.ASM9) { } : new SignatureVisitor(Opcodes.ASM9) {
                    @Override
                    public SignatureVisitor visitTypeArgument(char wildcard) {
                        return new SignatureVisitor(Opcodes.ASM9) {
                            private String array = "";

                            @Override
                            public SignatureVisitor visitArrayType() {
                                array += "[";
                                return this;
                            }

                            @Override
                            public void visitBaseType(char desc) {
                                if (found[0] == null) found[0] = array + desc;
                            }

                            @Override
                            public void visitClassType(String name) {
                                if (found[0] == null) found[0] = array + "L" + name + ";";
                            }

                            @Override
                            public void visitInnerClassType(String name) {
                                found[0] = found[0].substring(0, found[0].length() - 1) + "$" + name + ";";
                            }

                            @Override
                            public SignatureVisitor visitTypeArgument(char ignored) {
                                return new SignatureVisitor(Opcodes.ASM9) { };
                            }
                        };
                    }
                };
            }
        });
        return found[0] == null ? null : Type.getType(found[0]);
    }
}
