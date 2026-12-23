package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.MemberInfo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Empty classes in place of game classes that no longer exist. A mod that builds on such a class
 * can then still load, and only the part that needed it does nothing.
 */
final class StandIns {
    /** How the mod uses a class, for when the old game is not at hand to look at. */
    private static final class Use {
        boolean asInterface;
        final Set<String> methods = new LinkedHashSet<>(); // "s" or "v", then name + desc
        final Map<String, String> fields = new LinkedHashMap<>(); // "s" or "v", then name -> desc
    }

    private final String home;
    private final ClassRewriter rewriter;
    private final Map<String, String> names = new LinkedHashMap<>();
    private final Map<String, Use> uses = new LinkedHashMap<>();

    StandIns(String home, ClassRewriter rewriter) {
        this.home = home;
        this.rewriter = rewriter;
    }

    String nameFor(String gone) {
        String name = names.get(gone);
        if (name == null) {
            names.put(gone, name = home + gone);
            uses.put(gone, new Use());
        }
        return name;
    }

    boolean isStandIn(String hostName) {
        return hostName.startsWith(home);
    }

    boolean covers(String sourceName) {
        return names.containsKey(sourceName);
    }

    void usedAsInterface(String gone) {
        uses.get(gone).asInterface = true;
    }

    void usedMethod(String gone, boolean isStatic, boolean itf, String name, String desc) {
        Use use = uses.get(gone);
        use.asInterface |= itf;
        use.methods.add((isStatic ? "s" : "v") + name + desc);
    }

    void usedField(String gone, boolean isStatic, String name, String desc) {
        uses.get(gone).fields.put((isStatic ? "s" : "v") + name, desc);
    }

    /** Writes them all. Writing one can call for another, so this goes on until none is left. */
    Map<String, byte[]> write(GameIndex source, GameIndex host, Shapes shapes) {
        Map<String, byte[]> done = new LinkedHashMap<>();
        while (done.size() < names.size()) {
            for (String gone : new ArrayList<>(names.keySet())) {
                String name = names.get(gone);
                if (!done.containsKey(name)) done.put(name, write(gone, name, source == null ? null : source.get(gone), host, shapes));
            }
        }
        return done;
    }

    private byte[] write(String gone, String name, ClassInfo outline, GameIndex host, Shapes shapes) {
        Use use = uses.get(gone);
        boolean itf = outline == null ? use.asInterface : outline.isInterface();
        String parent = "java/lang/Object";
        List<String> interfaces = new ArrayList<>();
        if (outline != null) {
            if (!itf && outline.superName != null) {
                String there = rewriter.map(outline.superName);
                ClassInfo info = host.get(there);
                if (info == null || !info.isInterface()) parent = there;
                else interfaces.add(there);
            }
            for (String i : outline.interfaces) {
                String there = rewriter.map(i);
                ClassInfo info = host.get(there);
                if (info == null || info.isInterface()) interfaces.add(there);
            }
        }
        boolean isAbstract = itf || outline != null && outline.isAbstract();
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | (itf ? Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT : Opcodes.ACC_SUPER)
                | (isAbstract ? Opcodes.ACC_ABSTRACT : 0), name, null, parent, interfaces.toArray(new String[0]));
        Set<String> written = new LinkedHashSet<>();
        if (outline != null) {
            for (MemberInfo field : outline.fields.values()) field(cw, written, itf, field.isStatic(), field.name, rewriter.mapDesc(field.desc));
            for (MemberInfo method : outline.methods.values()) {
                if (method.name.equals("<clinit>") || method.isPrivate() && !method.name.equals("<init>")) continue;
                if (method.name.equals("<init>")) {
                    constructor(cw, written, parent, rewriter.mapMethodDesc(method.desc), host, shapes);
                    continue;
                }
                // Something it had from its parent works better the way the parent does it now.
                if (!method.isStatic() && rewriter.overrides(outline.name, method.name, method.desc) != null) continue;
                method(cw, written, method.isStatic(), itf && !method.isStatic() && method.isAbstract() || isAbstract && method.isAbstract(),
                        method.name, rewriter.mapMethodDesc(method.desc));
            }
        }
        for (Map.Entry<String, String> field : use.fields.entrySet()) {
            field(cw, written, itf, field.getKey().charAt(0) == 's', field.getKey().substring(1), field.getValue());
        }
        for (String used : use.methods) {
            int open = used.indexOf('(');
            String method = used.substring(1, open);
            if (method.equals("<init>")) constructor(cw, written, parent, used.substring(open), host, shapes);
            else method(cw, written, used.charAt(0) == 's', false, method, used.substring(open));
        }
        if (!itf && written.stream().noneMatch(m -> m.startsWith("<init>"))) constructor(cw, written, parent, "()V", host, shapes);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void field(ClassWriter cw, Set<String> written, boolean itf, boolean isStatic, String name, String desc) {
        if (!written.add(name)) return;
        cw.visitField(Opcodes.ACC_PUBLIC | (isStatic || itf ? Opcodes.ACC_STATIC : 0) | (itf ? Opcodes.ACC_FINAL : 0), name, desc, null, null).visitEnd();
    }

    private static void method(ClassWriter cw, Set<String> written, boolean isStatic, boolean isAbstract, String name, String desc) {
        if (!written.add(name + desc)) return;
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | (isStatic ? Opcodes.ACC_STATIC : 0) | (isAbstract ? Opcodes.ACC_ABSTRACT : 0),
                name, desc, null, null);
        if (!isAbstract) {
            Type result = Type.getReturnType(desc);
            mv.visitCode();
            Shapes.nothing(mv, result);
            mv.visitInsn(result.getOpcode(Opcodes.IRETURN));
            mv.visitMaxs(0, 0);
        }
        mv.visitEnd();
    }

    private static void constructor(ClassWriter cw, Set<String> written, String parent, String desc, GameIndex host, Shapes shapes) {
        if (!written.add("<init>" + desc)) return;
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", desc, null, null);
        MemberInfo above = shapes.closestConstructor(host.get(parent), Type.getArgumentTypes(desc));
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        String wanted = above == null ? "()V" : above.desc;
        shapes.push(mv, Type.getArgumentTypes(desc), 1, Type.getArgumentTypes(wanted));
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, parent, "<init>", wanted, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
