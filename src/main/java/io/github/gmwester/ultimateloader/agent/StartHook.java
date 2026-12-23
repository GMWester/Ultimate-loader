package io.github.gmwester.ultimateloader.agent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Has Forge or NeoForge start the Fabric mods at the moment it lets its own mods register things.
 * Fabric mods register blocks and items the way the game does, so for them that way is opened too.
 */
public final class StartHook implements ClassFileTransformer {
    static final String START = "io/github/gmwester/ultimateloader/bridge/FabricStart";

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> redefined, ProtectionDomain domain, byte[] content) {
        if (name == null) return null;
        final boolean registers = name.equals("net/minecraftforge/registries/GameData") || name.equals("net/neoforged/neoforge/registries/GameData")
                || name.equals("net/neoforged/neoforge/registries/RegistryManager");
        final boolean locks = name.startsWith("net/minecraftforge/registries/Namespaced");
        if (!registers && !locks) return null;
        try {
            ClassReader reader = new ClassReader(content);
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
                    MethodVisitor next = super.visitMethod(access, method, desc, signature, exceptions);
                    if (locks) return new Unlocked(next);
                    return isStart(name, method, access) ? new Starting(next, name) : next;
                }
            }, 0);
            return writer.toByteArray();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The first of these to run is where registration begins. The names changed over the years. */
    private static boolean isStart(String owner, String method, int access) {
        if ((access & Opcodes.ACC_STATIC) == 0) return false;
        // Here the registries are only opened inside postRegisterEvents, which then calls this for each of them.
        if (owner.endsWith("/RegistryManager")) return method.equals("postRegisterEvent");
        return method.equals("postRegisterEvents") || method.equals("generateRegistryEvents") || method.equals("fireRegistryEvents");
    }

    private static final class Starting extends MethodVisitor {
        private final String owner;

        Starting(MethodVisitor next, String owner) {
            super(Opcodes.ASM9, next);
            this.owner = owner;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            super.visitLdcInsn(Type.getObjectType(owner));
            super.visitMethodInsn(Opcodes.INVOKESTATIC, START, "run", "(Ljava/lang/Class;)V", false);
        }
    }

    /** Forge's versions of the game's registries turn everyone away who does not use Forge's own way in. */
    private static final class Unlocked extends MethodVisitor {
        Unlocked(MethodVisitor next) {
            super(Opcodes.ASM9, next);
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String field, String desc) {
            super.visitFieldInsn(opcode, owner, field, desc);
            if (opcode == Opcodes.GETFIELD && field.equals("locked") && desc.equals("Z")) {
                super.visitInsn(Opcodes.POP);
                super.visitInsn(Opcodes.ICONST_0);
            }
        }
    }
}
