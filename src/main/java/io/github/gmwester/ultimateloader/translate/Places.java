package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.link.Target;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Compares two versions of the same code by what they call and read, in order. */
final class Places {
    /** Past this, methods are too long to compare in full. */
    private static final int LONGEST = 3000;

    /** One thing a method does that has a name: a call, or access to a field. */
    static final class Step {
        /** Like {@code owner.name}. Shapes change more often than names. */
        final String name;
        final AbstractInsnNode insn;

        Step(String name, AbstractInsnNode insn) {
            this.name = name;
            this.insn = insn;
        }
    }

    private Places() {}

    /** @param names turns the names in this method into those of the other one, or null when they are the same */
    static List<Step> steps(MethodNode method, NameMap names) {
        List<Step> steps = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                Target there = names == null || GameIndex.isJavas(call.owner) ? null : names.method(call.owner, call.name, call.desc);
                steps.add(new Step(there == null ? call.owner + "." + call.name : there.owner + "." + there.name, insn));
            } else if (insn instanceof FieldInsnNode) {
                FieldInsnNode access = (FieldInsnNode) insn;
                Target there = names == null ? null : names.field(access.owner, access.name, access.desc);
                steps.add(new Step((there == null ? access.owner + "." + access.name : there.owner + "." + there.name) + ":", insn));
            }
        }
        return steps;
    }

    /** For each step of the first list the same one in the second, or -1. Order is kept, so what lies between two of them stays between them. */
    static int[] align(List<Step> old, List<Step> now) {
        int[] same = new int[old.size()];
        Arrays.fill(same, -1);
        int m = Math.min(old.size(), LONGEST);
        int n = Math.min(now.size(), LONGEST);
        int[][] longest = new int[m + 1][n + 1];
        for (int i = m - 1; i >= 0; i--) {
            for (int j = n - 1; j >= 0; j--) {
                longest[i][j] = old.get(i).name.equals(now.get(j).name) ? longest[i + 1][j + 1] + 1 : Math.max(longest[i + 1][j], longest[i][j + 1]);
            }
        }
        for (int i = 0, j = 0; i < m && j < n; ) {
            if (old.get(i).name.equals(now.get(j).name)) same[i++] = j++;
            else if (longest[i + 1][j] >= longest[i][j + 1]) i++;
            else j++;
        }
        return same;
    }

    /** From 0 for nothing in common to 1 for doing the same things. */
    static double alike(List<Step> a, List<Step> b) {
        if (a.isEmpty() && b.isEmpty()) return 1;
        Map<String, Integer> left = new HashMap<>();
        for (Step step : a) left.merge(step.name, 1, Integer::sum);
        int shared = 0;
        for (Step step : b) {
            Integer more = left.get(step.name);
            if (more == null || more == 0) continue;
            left.put(step.name, more - 1);
            shared++;
        }
        return 2.0 * shared / (a.size() + b.size());
    }

    /** What a call takes, with the object it is made on in front. */
    static Type[] takes(AbstractInsnNode insn) {
        if (insn instanceof FieldInsnNode) {
            FieldInsnNode access = (FieldInsnNode) insn;
            Type owner = Type.getObjectType(access.owner);
            Type value = Type.getType(access.desc);
            switch (access.getOpcode()) {
                case Opcodes.GETSTATIC: return new Type[0];
                case Opcodes.PUTSTATIC: return new Type[] {value};
                case Opcodes.GETFIELD: return new Type[] {owner};
                default: return new Type[] {owner, value};
            }
        }
        MethodInsnNode call = (MethodInsnNode) insn;
        Type[] arguments = Type.getArgumentTypes(call.desc);
        if (call.getOpcode() == Opcodes.INVOKESTATIC || call.name.equals("<init>")) return arguments;
        Type[] all = new Type[arguments.length + 1];
        all[0] = Type.getObjectType(call.owner);
        System.arraycopy(arguments, 0, all, 1, arguments.length);
        return all;
    }

    static Type gives(AbstractInsnNode insn) {
        if (insn instanceof FieldInsnNode) {
            boolean reads = insn.getOpcode() == Opcodes.GETFIELD || insn.getOpcode() == Opcodes.GETSTATIC;
            return reads ? Type.getType(((FieldInsnNode) insn).desc) : Type.VOID_TYPE;
        }
        MethodInsnNode call = (MethodInsnNode) insn;
        return call.name.equals("<init>") ? Type.getObjectType(call.owner) : Type.getReturnType(call.desc);
    }

    /** The variables a method has at some point, its arguments included, or null when the class does not say. */
    static List<Type> variables(MethodNode method, AbstractInsnNode at) {
        if (method.localVariables == null || method.localVariables.isEmpty()) return null;
        int place = method.instructions.indexOf(at);
        java.util.Set<Integer> named = new java.util.HashSet<>();
        java.util.TreeMap<Integer, Type> byIndex = new java.util.TreeMap<>();
        for (LocalVariableNode variable : method.localVariables) {
            named.add(variable.index);
            if (variable.index == 0 && (method.access & Opcodes.ACC_STATIC) == 0) continue; // this
            // Mixin still knows a variable right behind the last thing its block does.
            if (method.instructions.indexOf(variable.start) <= place && place <= method.instructions.indexOf(variable.end)) byIndex.put(variable.index, Type.getType(variable.desc));
        }
        // Java makes some variables itself, for example to go through a list, and those have no name.
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null && insn != at; insn = insn.getNext()) {
            if (insn.getOpcode() != Opcodes.ASTORE || named.contains(((VarInsnNode) insn).var) || !(insn.getPrevious() instanceof MethodInsnNode)) continue;
            Type type = gives(insn.getPrevious());
            if (type.getSort() != Type.VOID) byIndex.put(((VarInsnNode) insn).var, type);
        }
        return new ArrayList<>(byIndex.values());
    }

    /** Whether a method ever looks at one of its arguments. */
    static boolean uses(MethodNode method, int argument) {
        Type[] takes = Type.getArgumentTypes(method.desc);
        int local = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        for (int i = 0; i < argument; i++) local += takes[i].getSize();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode && ((VarInsnNode) insn).var == local && insn.getOpcode() < Opcodes.ISTORE) return true;
            if (insn instanceof IincInsnNode && ((IincInsnNode) insn).var == local) return true;
        }
        return false;
    }
}
