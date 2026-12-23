package io.github.gmwester.ultimateloader.agent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Sees how far a start gets. The class of the game's server has had the same name in every version, and one is
 * made whenever a world is opened, also when playing alone. The new code only calls Java itself, because our own
 * classes cannot be seen from there.
 */
final class Watch implements ClassFileTransformer {
    static final String WORLD = "ultimateloader.world";
    private static final String SERVER = "net/minecraft/server/MinecraftServer";
    /** How long a world has to be open before the mods count as working. */
    private static final int SECONDS = 15;

    /** Follows the game from now on. */
    static void begin(LastStart start) {
        System.clearProperty(WORLD);
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            if (thread.getName().equals("main")) start.ended(null, error);
            if (before != null) {
                before.uncaughtException(thread, error);
            } else {
                System.err.print("Exception in thread \"" + thread.getName() + "\" ");
                error.printStackTrace();
            }
        });
        Thread watch = new Thread(() -> {
            try {
                while (System.getProperty(WORLD) == null) Thread.sleep(1000);
                Thread.sleep(SECONDS * 1000);
                start.good();
            } catch (InterruptedException e) {
                // The game is over.
            }
        }, "Ultimate Loader");
        watch.setDaemon(true);
        watch.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> start.ended(exit(), null), "Ultimate Loader end"));
    }

    /** What led to the call that is ending the program, or null when it ended because nothing was left to do. */
    private static StackTraceElement[] exit() {
        for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
            for (StackTraceElement frame : entry.getValue()) {
                if (frame.getClassName().equals("java.lang.Runtime") && frame.getMethodName().equals("exit")) return entry.getValue();
            }
        }
        return null;
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> redefined, ProtectionDomain domain, byte[] content) {
        if (!SERVER.equals(name)) return null;
        try {
            ClassReader reader = new ClassReader(content);
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
                    MethodVisitor next = super.visitMethod(access, method, desc, signature, exceptions);
                    return !method.equals("<init>") ? next : new MethodVisitor(Opcodes.ASM9, next) {
                        @Override
                        public void visitInsn(int opcode) {
                            if (opcode == Opcodes.RETURN) {
                                super.visitLdcInsn(WORLD);
                                super.visitLdcInsn("open");
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/System", "setProperty", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", false);
                                super.visitInsn(Opcodes.POP);
                            }
                            super.visitInsn(opcode);
                        }
                    };
                }
            }, 0);
            return writer.toByteArray();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
