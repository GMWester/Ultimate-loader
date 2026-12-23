package io.github.gmwester.ultimateloader.agent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Since 26.4 the game describes to players who may use a command, and stops when a condition is of a kind it cannot describe. Those
 * of older mods are any code at all. Such commands are shown to everyone now. Who may use them is still checked when someone does.
 */
final class AnyCondition implements ClassFileTransformer {
    private static final String BOX = "net/minecraft/commands/CommandBox";
    private static final String CHECK = "net/minecraft/server/permissions/PermissionProviderCheck";

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> redefined, ProtectionDomain domain, byte[] content) {
        if (!BOX.equals(name)) return null;
        try {
            ClassReader reader = new ClassReader(content);
            ClassWriter writer = new ClassWriter(reader, 0);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
                    MethodVisitor next = super.visitMethod(access, method, desc, signature, exceptions);
                    if (!method.equals("convertNodePermissionCheck") || !desc.endsWith(")Ljava/util/function/Predicate;")) return next;
                    return new MethodVisitor(Opcodes.ASM9, next) {
                        @Override
                        public void visitInsn(int opcode) {
                            if (opcode != Opcodes.ATHROW) {
                                super.visitInsn(opcode);
                                return;
                            }
                            super.visitInsn(Opcodes.POP);
                            super.visitFieldInsn(Opcodes.GETSTATIC, CHECK, "ALWAYS_PASS", "L" + CHECK + ";");
                            super.visitInsn(Opcodes.ARETURN);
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
