package io.github.gmwester.ultimateloader.agent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Makes a mod loader look for mods in the folder we prepared. Fabric and Quilt have a setting for
 * that. Forge and NeoForge do not, so the few places where they look the folder up are rewritten as
 * they load. The new code only calls Java itself, because our own classes cannot be seen from there.
 */
public final class FolderRedirect implements ClassFileTransformer {
    /** The prepared stand-in for the game folder. */
    public static final String ROOT = "ultimateloader.root";
    /** The mods folder inside it. */
    public static final String MODS = "ultimateloader.mods";

    private static final String PATH = "Ljava/nio/file/Path;";
    private static final String FILE_PARENT = "ultimateloader$parent";
    private static final String FILE_PARENT_FORM = "(Ljava/io/File;Ljava/lang/String;)Ljava/io/File;";

    /** Read once: asking for a setting while a class loads can need that very class. Old Forge checks such questions with code of its own. */
    private final boolean on = System.getProperty(MODS) != null;

    @Override
    public byte[] transform(ClassLoader loader, final String name, Class<?> redefined, ProtectionDomain domain, byte[] content) {
        if (name == null || !on) return null;
        final boolean files = usesFiles(name);
        if (!files && !usesPaths(name)) return null;
        try {
            ClassReader reader = new ClassReader(content);
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            Rewriter rewriter = new Rewriter(writer, name, files);
            reader.accept(rewriter, 0);
            return rewriter.changed ? writer.toByteArray() : null;
        } catch (RuntimeException e) {
            return null; // the loader keeps its own folder
        }
    }

    private static boolean usesPaths(String name) {
        return (name.startsWith("net/neoforged/fml/loading/") || name.startsWith("net/minecraftforge/fml/loading/")
                || name.startsWith("net/fabricmc/loader/") || name.startsWith("org/quiltmc/loader/")) && !name.endsWith("/FMLPaths");
    }

    private static boolean usesFiles(String name) {
        return name.endsWith("/fml/common/Loader") || name.endsWith("/fml/relauncher/CoreModManager")
                || name.endsWith("/fml/relauncher/libraries/LibraryManager") || name.startsWith("com/mumfrey/liteloader/launch/");
    }

    private static final class Rewriter extends ClassVisitor {
        private final String name;
        private final boolean files;
        private boolean changed;
        private boolean needsParent;
        private boolean isInterface;

        Rewriter(ClassVisitor next, String name, boolean files) {
            super(Opcodes.ASM9, next);
            this.name = name;
            this.files = files;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            isInterface = (access & Opcodes.ACC_INTERFACE) != 0;
            super.visit(version, access, name, signature, superName, interfaces);
        }

        @Override
        public MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
            MethodVisitor next = super.visitMethod(access, method, desc, signature, exceptions);
            return isInterface ? next : files ? new FileLookups(next) : new PathLookups(next);
        }

        @Override
        public void visitEnd() {
            if (needsParent) writeParent();
            super.visitEnd();
        }

        /** {@code new File(gameDir, "mods/...")} becomes {@code new File(parent(gameDir, "mods/..."), "mods/...")}. */
        private final class FileLookups extends MethodVisitor {
            FileLookups(MethodVisitor next) {
                super(Opcodes.ASM9, next);
            }

            @Override
            public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean itf) {
                if (owner.equals("java/io/File") && method.equals("<init>") && desc.equals("(Ljava/io/File;Ljava/lang/String;)V")) {
                    // parent, child -> parent, child, better parent -> better parent, child
                    super.visitInsn(Opcodes.DUP2);
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, name, FILE_PARENT, FILE_PARENT_FORM, false);
                    super.visitInsn(Opcodes.SWAP);
                    super.visitInsn(Opcodes.DUP2_X1);
                    super.visitInsn(Opcodes.POP2);
                    super.visitInsn(Opcodes.POP);
                    needsParent = true;
                    changed = true;
                }
                super.visitMethodInsn(opcode, owner, method, desc, itf);
            }
        }

        private void writeParent() {
            MethodVisitor mv = super.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                    FILE_PARENT, FILE_PARENT_FORM, null, null);
            Label ours = new Label();
            Label theirs = new Label();
            mv.visitCode();
            mv.visitLdcInsn("mods");
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false);
            mv.visitJumpInsn(Opcodes.IFNE, ours);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitLdcInsn("mods" + java.io.File.separator);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "startsWith", "(Ljava/lang/String;)Z", false);
            mv.visitJumpInsn(Opcodes.IFEQ, theirs);
            mv.visitLabel(ours);
            mv.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
            mv.visitTypeInsn(Opcodes.NEW, "java/io/File");
            mv.visitInsn(Opcodes.DUP);
            property(mv, ROOT);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/io/File", "<init>", "(Ljava/lang/String;)V", false);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(theirs);
            mv.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        /** {@code FMLPaths.MODSDIR.get()} and {@code gameDir.resolve("mods")} become the prepared folder. */
        private final class PathLookups extends MethodVisitor {
            private boolean afterModsDir;
            private boolean afterModsText;

            PathLookups(MethodVisitor next) {
                super(Opcodes.ASM9, next);
            }

            @Override
            public void visitFieldInsn(int opcode, String owner, String field, String desc) {
                super.visitFieldInsn(opcode, owner, field, desc);
                forget();
                afterModsDir = opcode == Opcodes.GETSTATIC && field.equals("MODSDIR") && owner.endsWith("/FMLPaths");
            }

            @Override
            public void visitLdcInsn(Object value) {
                super.visitLdcInsn(value);
                forget();
                afterModsText = "mods".equals(value);
            }

            @Override
            public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean itf) {
                boolean dir = afterModsDir && owner.endsWith("/FMLPaths") && desc.equals("()" + PATH);
                if (afterModsText && owner.equals("java/nio/file/Path") && method.equals("resolve")
                        && desc.equals("(Ljava/lang/String;)" + PATH)) {
                    super.visitInsn(Opcodes.POP);
                    property(mv, MODS); // a full path, and resolving one gives it back unchanged
                    changed = true;
                }
                super.visitMethodInsn(opcode, owner, method, desc, itf);
                forget();
                if (dir) {
                    super.visitInsn(Opcodes.POP);
                    property(mv, MODS);
                    super.visitInsn(Opcodes.ICONST_0);
                    super.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/String");
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, "java/nio/file/Paths", "get",
                            "(Ljava/lang/String;[Ljava/lang/String;)" + PATH, false);
                    changed = true;
                }
            }

            private void forget() {
                afterModsDir = false;
                afterModsText = false;
            }

            @Override
            public void visitInsn(int opcode) {
                super.visitInsn(opcode);
                forget();
            }

            @Override
            public void visitVarInsn(int opcode, int variable) {
                super.visitVarInsn(opcode, variable);
                forget();
            }

            @Override
            public void visitTypeInsn(int opcode, String type) {
                super.visitTypeInsn(opcode, type);
                forget();
            }

            @Override
            public void visitJumpInsn(int opcode, Label label) {
                super.visitJumpInsn(opcode, label);
                forget();
            }
        }
    }

    private static void property(MethodVisitor mv, String key) {
        mv.visitLdcInsn(key);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/System", "getProperty", "(Ljava/lang/String;)Ljava/lang/String;", false);
    }
}
