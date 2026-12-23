package io.github.gmwester.ultimateloader.agent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Some launchers let Forge and NeoForge make their changed game files at the first start, in the same
 * run of Java. The mods can only be translated after that, so it is done when the loader itself starts.
 */
final class LateStart implements ClassFileTransformer {
    private static final Set<String> STARTERS = new HashSet<>(Arrays.asList("cpw/mods/bootstraplauncher/BootstrapLauncher", "cpw/mods/modlauncher/Launcher",
            "net/minecraftforge/bootstrap/ForgeBootstrap", "net/minecraftforge/bootstrap/Bootstrap", "net/neoforged/fml/startup/Client", "net/neoforged/fml/startup/Server"));

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> redefined, ProtectionDomain domain, byte[] content) {
        if (name == null || !STARTERS.contains(name)) return null;
        try {
            ClassReader reader = new ClassReader(content);
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
                    MethodVisitor next = super.visitMethod(access, method, desc, signature, exceptions);
                    boolean main = method.equals("main") && desc.equals("([Ljava/lang/String;)V") && (access & Opcodes.ACC_STATIC) != 0;
                    return main ? new Calling(next) : next;
                }
            }, 0);
            return writer.toByteArray();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static final class Calling extends MethodVisitor {
        Calling(MethodVisitor next) {
            super(Opcodes.ASM9, next);
        }

        /** The loader may sit in a module of its own that cannot see us, so it has to ask for us by name. */
        @Override
        public void visitCode() {
            super.visitCode();
            super.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/ClassLoader", "getSystemClassLoader", "()Ljava/lang/ClassLoader;", false);
            super.visitLdcInsn(Type.getObjectType(Type.getInternalName(Agent.class)).getClassName());
            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/ClassLoader", "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;", false);
            super.visitLdcInsn("late");
            super.visitInsn(Opcodes.ICONST_0);
            super.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Class");
            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Class", "getMethod", "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;", false);
            super.visitInsn(Opcodes.ACONST_NULL);
            super.visitInsn(Opcodes.ICONST_0);
            super.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/reflect/Method", "invoke", "(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;", false);
            super.visitInsn(Opcodes.POP);
        }
    }
}
