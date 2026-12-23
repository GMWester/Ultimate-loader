package io.github.gmwester.ultimateloader.translate;

import static org.objectweb.asm.Opcodes.*;

import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.ClassSource;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.MemberInfo;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.SimpleVerifier;

/**
 * Looks over the rewritten classes the way Java will. A single bad method makes Java refuse the whole
 * class, so such a method is emptied here and the rest of the class lives on.
 */
final class MethodGuard {
    private final GameIndex index;
    private final Set<String> own;
    private final String helper;
    private final String modId;
    private final Notes notes;
    private final io.github.gmwester.ultimateloader.translate.Rules duties;
    private final Shapes shapes;

    MethodGuard(final Map<String, ClassNode> nodes, final Map<String, byte[]> written, GameIndex host, String helper, String modId, Notes notes,
            io.github.gmwester.ultimateloader.translate.Rules rules, Shapes shapes) {
        this.duties = rules;
        this.shapes = shapes;
        this.own = nodes.keySet();
        this.helper = helper;
        this.modId = modId;
        this.notes = notes;
        this.index = new GameIndex(new GameIndex.Outlines() {
            @Override
            public ClassInfo outline(String name) {
                ClassNode node = nodes.get(name);
                if (node != null) return ClassInfo.of(node);
                byte[] content = written.get(name);
                return content == null ? null : ClassInfo.read(content);
            }

            @Override
            public byte[] find(String name) {
                return written.get(name);
            }

            @Override
            public Set<String> names() {
                return nodes.keySet();
            }
        }, host.asSource());
    }

    void check(ClassNode node) {
        fillAbstract(node);
        for (MethodNode method : node.methods) {
            if ((method.access & (ACC_ABSTRACT | ACC_NATIVE)) != 0) continue;
            String problem = problem(node, method);
            if (problem == null) continue;
            notes.add(Notes.Kind.METHOD, node.name + "." + method.name + method.desc + " (" + problem + ")");
            empty(node, method);
        }
    }

    /** The game may have given a parent class new duties that the mod knows nothing about. */
    private void fillAbstract(ClassNode node) {
        if ((node.access & (ACC_ABSTRACT | ACC_INTERFACE)) != 0 || !index.isComplete(node.name)) return;
        Set<String> done = new HashSet<>();
        List<MemberInfo> missing = new ArrayList<>();
        for (ClassInfo above : index.lineage(node.name)) {
            if (own.contains(above.name)) continue;
            for (MemberInfo method : above.methods.values()) {
                if (!method.isAbstract() || !done.add(method.name + method.desc)) continue;
                MemberInfo filled = index.method(node.name, method.name, method.desc);
                if (filled == null || filled.isAbstract()) missing.add(method);
            }
        }
        for (MemberInfo method : missing) {
            if (index.get("java/lang/Object").methods.containsKey(method.name + method.desc)) continue;
            MethodNode body = new MethodNode(ACC_PUBLIC, method.name, method.desc, null, null);
            Type result = Type.getReturnType(method.desc);
            io.github.gmwester.ultimateloader.translate.Rules.Use by = duties == null ? null : duties.duty(method.owner.name, method.name, method.desc);
            if (by != null) {
                Type[] takes = Type.getArgumentTypes(method.desc);
                Type[] have = new Type[takes.length + 1];
                have[0] = Type.getObjectType(node.name);
                System.arraycopy(takes, 0, have, 1, takes.length);
                shapes.write(body, by, have, result, use -> { });
                body.visitInsn(result.getOpcode(IRETURN));
                body.visitMaxs(8, 1 + Type.getArgumentsAndReturnSizes(method.desc) / 4);
                node.methods.add(body);
                continue;
            }
            Shapes.empty(body, result);
            body.visitInsn(result.getOpcode(IRETURN));
            body.visitMaxs(2, 1 + Type.getArgumentsAndReturnSizes(method.desc) / 4);
            node.methods.add(body);
            notes.add(Notes.Kind.ABSTRACT, node.name + "." + method.name + method.desc);
        }
    }

    private String problem(ClassNode node, MethodNode method) {
        List<Type> interfaces = new ArrayList<>();
        for (String i : node.interfaces) interfaces.add(Type.getObjectType(i));
        Type parent = node.superName == null ? null : Type.getObjectType(node.superName);
        try {
            new Analyzer<>(new Rules(Type.getObjectType(node.name), parent, interfaces, (node.access & ACC_INTERFACE) != 0))
                    .analyzeAndComputeMaxs(node.name, method);
            return null;
        } catch (AnalyzerException e) {
            return String.valueOf(e.getMessage()).replaceAll("\\s+", " ");
        } catch (RuntimeException e) {
            // The checker itself gave up. Java has the last word then.
            return null;
        }
    }

    /** Java's rules, on classes that are only known by outline. What is not known is taken to be fine. */
    private final class Rules extends SimpleVerifier {
        Rules(Type current, Type parent, List<Type> interfaces, boolean isInterface) {
            super(ASM9, current, parent, interfaces, isInterface);
        }

        @Override
        protected boolean isInterface(Type type) {
            ClassInfo info = type.getSort() == Type.OBJECT ? index.get(type.getInternalName()) : null;
            return info != null && info.isInterface();
        }

        @Override
        protected Type getSuperClass(Type type) {
            ClassInfo info = type.getSort() == Type.OBJECT ? index.get(type.getInternalName()) : null;
            if (type.getSort() == Type.ARRAY) return Type.getObjectType("java/lang/Object");
            if (info == null) return type.getInternalName().equals("java/lang/Object") ? null : Type.getObjectType("java/lang/Object");
            return info.superName == null ? null : Type.getObjectType(info.superName);
        }

        @Override
        protected boolean isAssignableFrom(Type to, Type from) {
            if (to.equals(from) || to.getDescriptor().equals("Ljava/lang/Object;")) return true;
            if (to.getSort() == Type.ARRAY && from.getSort() == Type.ARRAY) {
                Type t = Type.getType(to.getDescriptor().substring(1));
                Type f = Type.getType(from.getDescriptor().substring(1));
                if (t.getSort() < Type.ARRAY || f.getSort() < Type.ARRAY) return t.equals(f);
                return isAssignableFrom(t, f);
            }
            if (from.getSort() == Type.ARRAY) return isInterface(to);
            if (to.getSort() == Type.ARRAY) return false;
            ClassInfo wanted = index.get(to.getInternalName());
            if (wanted == null || wanted.isInterface() || !index.isComplete(from.getInternalName())) return true;
            return index.isKind(from.getInternalName(), to.getInternalName());
        }
    }

    private void empty(ClassNode node, MethodNode method) {
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        if (method.localVariables != null) method.localVariables.clear();
        method.visibleLocalVariableAnnotations = null;
        method.invisibleLocalVariableAnnotations = null;
        String what = node.name.replace('/', '.') + "." + method.name;
        if (method.name.equals("<init>")) {
            // An object cannot be left half made, so making one has to fail.
            method.visitTypeInsn(NEW, "java/lang/UnsupportedOperationException");
            method.visitInsn(DUP);
            method.visitLdcInsn(what + " could not be carried over to this version of Minecraft");
            method.visitMethodInsn(INVOKESPECIAL, "java/lang/UnsupportedOperationException", "<init>", "(Ljava/lang/String;)V", false);
            method.visitInsn(ATHROW);
        } else {
            method.visitLdcInsn(modId);
            method.visitLdcInsn(what);
            method.visitMethodInsn(INVOKESTATIC, helper, "missing", "(Ljava/lang/String;Ljava/lang/String;)V", false);
            Type result = Type.getReturnType(method.desc);
            Shapes.empty(method, result);
            method.visitInsn(result.getOpcode(IRETURN));
        }
        method.visitMaxs(4, Type.getArgumentsAndReturnSizes(method.desc) / 4 + 1);
    }
}
