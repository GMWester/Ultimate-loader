package io.github.gmwester.ultimateloader.agent;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.util.CheckClassAdapter;

/** Classes here have the same shape as the real loaders' folder lookups, taken from their sources. */
class FolderRedirectTest {
    private static final String PATH = "Ljava/nio/file/Path;";
    @TempDir Path dir;
    private Path root;
    private final Map<String, byte[]> classes = new HashMap<>();

    @BeforeEach
    void setUp() {
        root = dir.resolve("Mein Ordner \u00fc 1");
        System.setProperty(FolderRedirect.ROOT, root.toString());
        System.setProperty(FolderRedirect.MODS, root.resolve("mods").toString());
    }

    @AfterEach
    void tearDown() {
        System.clearProperty(FolderRedirect.ROOT);
        System.clearProperty(FolderRedirect.MODS);
    }

    private static ClassWriter type(String name, int version) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(version, ACC_PUBLIC, name, null, "java/lang/Object", null);
        return cw;
    }

    private Class<?> load(String name, ClassWriter cw) throws Exception {
        cw.visitEnd();
        byte[] original = cw.toByteArray();
        byte[] changed = new FolderRedirect().transform(null, name, null, null, original);
        byte[] result = changed == null ? original : changed;
        StringWriter complaints = new StringWriter();
        CheckClassAdapter.verify(new ClassReader(result), new Loading(), false, new PrintWriter(complaints));
        assertEquals("", complaints.toString());
        classes.put(name.replace('/', '.'), result);
        return new Loading().loadClass(name.replace('/', '.'));
    }

    private class Loading extends ClassLoader {
        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] content = classes.get(name);
            if (content == null) throw new ClassNotFoundException(name);
            return defineClass(name, content, 0, content.length);
        }
    }

    /** The FMLPaths enum, reduced to what the lookups touch. */
    private void fmlPaths(String owner) {
        ClassWriter cw = type(owner, V1_8);
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "MODSDIR", "L" + owner + ";", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        MethodVisitor clinit = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitTypeInsn(NEW, owner);
        clinit.visitInsn(DUP);
        clinit.visitMethodInsn(INVOKESPECIAL, owner, "<init>", "()V", false);
        clinit.visitFieldInsn(PUTSTATIC, owner, "MODSDIR", "L" + owner + ";");
        clinit.visitInsn(RETURN);
        clinit.visitMaxs(0, 0);
        for (String method : new String[] {"get", "relative"}) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, method, "()" + PATH, null, null);
            mv.visitCode();
            constantPath(mv, method.equals("get") ? "/original/mods" : "mods");
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
        }
        cw.visitEnd();
        classes.put(owner.replace('/', '.'), cw.toByteArray());
    }

    private static void constantPath(MethodVisitor mv, String path) {
        mv.visitLdcInsn(path);
        mv.visitInsn(ICONST_0);
        mv.visitTypeInsn(ANEWARRAY, "java/lang/String");
        mv.visitMethodInsn(INVOKESTATIC, "java/nio/file/Paths", "get", "(Ljava/lang/String;[Ljava/lang/String;)" + PATH, false);
    }

    @Test
    void forgeAndNeoForgeSinceMinecraft113() throws Exception {
        for (String base : new String[] {"net/minecraftforge/fml/loading/", "net/neoforged/fml/loading/"}) {
            fmlPaths(base + "FMLPaths");
            String name = base + "moddiscovery/ModsFolderLocator";
            ClassWriter cw = type(name, V17);
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "folder", "()" + PATH, null, null);
            mv.visitCode();
            mv.visitFieldInsn(GETSTATIC, base + "FMLPaths", "MODSDIR", "L" + base + "FMLPaths;");
            mv.visitMethodInsn(INVOKEVIRTUAL, base + "FMLPaths", "get", "()" + PATH, false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            assertEquals(root.resolve("mods"), load(name, cw).getMethod("folder").invoke(null));
        }
    }

    @Test
    void forgesEarlyServiceSearch() throws Exception {
        String base = "net/minecraftforge/fml/loading/";
        fmlPaths(base + "FMLPaths");
        String name = base + "ModDirTransformerDiscoverer";
        ClassWriter cw = type(name, V1_8);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "scan", "(" + PATH + ")" + PATH, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETSTATIC, base + "FMLPaths", "MODSDIR", "L" + base + "FMLPaths;");
        mv.visitMethodInsn(INVOKEVIRTUAL, base + "FMLPaths", "relative", "()" + PATH, false);
        mv.visitMethodInsn(INVOKEINTERFACE, "java/nio/file/Path", "resolve", "(" + PATH + ")" + PATH, true);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        assertEquals(root.resolve("mods"), load(name, cw).getMethod("scan", Path.class).invoke(null, Paths.get("/game")));
    }

    @Test
    void fabricVersionsWithoutTheirOwnSetting() throws Exception {
        String name = "net/fabricmc/loader/FabricLoader";
        ClassWriter cw = type(name, V1_8);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getModsDirectory", "(" + PATH + ")" + PATH, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitLdcInsn("mods");
        mv.visitMethodInsn(INVOKEINTERFACE, "java/nio/file/Path", "resolve", "(Ljava/lang/String;)" + PATH, true);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        assertEquals(root.resolve("mods"), load(name, cw).getMethod("getModsDirectory", Path.class).invoke(null, Paths.get("/game")));
    }

    private Class<?> oldForge(String name) throws Exception {
        ClassWriter cw = type(name, V1_6);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "file", "(Ljava/io/File;Ljava/lang/String;)Ljava/io/File;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, "java/io/File");
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESPECIAL, "java/io/File", "<init>", "(Ljava/io/File;Ljava/lang/String;)V", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        return load(name, cw);
    }

    @Test
    void forgeBeforeMinecraft113() throws Exception {
        for (String name : new String[] {"cpw/mods/fml/common/Loader", "net/minecraftforge/fml/common/Loader",
                "cpw/mods/fml/relauncher/CoreModManager", "net/minecraftforge/fml/relauncher/libraries/LibraryManager"}) {
            java.lang.reflect.Method file = oldForge(name).getMethod("file", File.class, String.class);
            File game = new File("/game");
            assertEquals(root.resolve("mods").toFile(), file.invoke(null, game, "mods"));
            assertEquals(root.resolve("mods").resolve("1.12.2").toFile(), file.invoke(null, game, "mods" + File.separator + "1.12.2"));
            assertEquals(new File(game, "config"), file.invoke(null, game, "config"));
            assertEquals(new File(game, "modsBackup"), file.invoke(null, game, "modsBackup"));
        }
    }

    @Test
    void otherClassesAreNotTouched() {
        for (String name : new String[] {"net/minecraft/client/Minecraft", "net/minecraftforge/fml/loading/FMLPaths", null}) {
            ClassWriter cw = type("x/Y", V1_8);
            cw.visitEnd();
            assertNull(new FolderRedirect().transform(null, name, null, null, cw.toByteArray()));
        }
        assertNull(new FolderRedirect().transform(null, "cpw/mods/fml/common/Loader", null, null, new byte[] {1, 2, 3}));
    }

    @Test
    void doesNothingWhenNoFolderWasPrepared() throws Exception {
        System.clearProperty(FolderRedirect.ROOT);
        System.clearProperty(FolderRedirect.MODS);
        java.lang.reflect.Method file = oldForge("cpw/mods/fml/common/Loader").getMethod("file", File.class, String.class);
        assertEquals(new File("/game", "mods"), file.invoke(null, new File("/game"), "mods"));
    }

    @Test
    void settingsAreNotReadWhileClassesLoad() throws Exception {
        // Old Forge checks every such read with a class that would have to be loaded first, which goes round in circles.
        FolderRedirect redirect = new FolderRedirect();
        tearDown();
        ClassWriter cw = type("net/minecraftforge/fml/common/Loader", V1_8);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "mods", "(Ljava/io/File;)Ljava/io/File;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, "java/io/File");
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitLdcInsn("mods");
        mv.visitMethodInsn(INVOKESPECIAL, "java/io/File", "<init>", "(Ljava/io/File;Ljava/lang/String;)V", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        cw.visitEnd();
        assertNotNull(redirect.transform(null, "net/minecraftforge/fml/common/Loader", null, null, cw.toByteArray()));
    }
}
