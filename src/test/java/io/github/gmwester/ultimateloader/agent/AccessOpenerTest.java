package io.github.gmwester.ultimateloader.agent;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class AccessOpenerTest {
    @Test
    void opensExactlyWhatIsListed() throws Exception {
        Map<String, byte[]> classes = Sources.compile("package g; final class E { private final int a = new java.util.Random().nextInt(); private int b; private E() {}"
                + " private int m() { return 1; } protected final int n() { return 2; } private int m(int x) { return x; } static final class In { } }");
        AccessOpener opener = new AccessOpener(new HashSet<>(Arrays.asList("g/E", "g/E.a", "g/E.<init>()V", "g/E.m()I", "g/E.n()I", "g/E$In")));
        ClassLoader loader = new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) {
                byte[] original = classes.get(name.replace('.', '/'));
                byte[] changed = opener.transform(null, name.replace('.', '/'), null, null, original);
                return defineClass(name, changed == null ? original : changed, 0, (changed == null ? original : changed).length);
            }
        };
        Class<?> e = loader.loadClass("g.E");
        assertEquals("public", Modifier.toString(e.getModifiers()));
        assertEquals("public", Modifier.toString(e.getDeclaredField("a").getModifiers()));
        assertEquals("private", Modifier.toString(e.getDeclaredField("b").getModifiers()));
        assertEquals("public", Modifier.toString(e.getDeclaredConstructor().getModifiers()));
        assertEquals("public", Modifier.toString(e.getDeclaredMethod("m").getModifiers()));
        assertEquals("private", Modifier.toString(e.getDeclaredMethod("m", int.class).getModifiers()));
        assertEquals("public", Modifier.toString(e.getDeclaredMethod("n").getModifiers()));
        assertEquals("public static", Modifier.toString(loader.loadClass("g.E$In").getModifiers()));
        assertNotNull(e.getDeclaredConstructor().newInstance());
    }

    @Test
    void leavesEverythingElseAlone() {
        AccessOpener opener = new AccessOpener(new HashSet<>(Arrays.asList("g/E")));
        assertNull(opener.transform(null, "g/F", null, null, new byte[] {1}));
        assertNull(opener.transform(null, null, null, null, new byte[] {1}));
        assertNull(opener.transform(null, "g/E", null, null, new byte[] {1}), "a class it cannot read stays as it is");
    }

    @Test
    void aClassKeepsCallingItsOwnPrivateMethod() throws Exception {
        // Another class may have a method of the same name below it. Loaders do that to the game's registries.
        Map<String, byte[]> classes = Sources.compile("package g; public class Up { private int m() { return 1; } public int up() { return m(); } }",
                "package g; public class Down extends Up { public int m() { return 2; } }");
        for (int version : new int[] {52, 65}) {
            ClassWriter writer = new ClassWriter(0);
            new ClassReader(classes.get("g/Up")).accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public void visit(int old, int access, String name, String signature, String superName, String[] interfaces) {
                    super.visit(Math.min(version, Integer.parseInt(System.getProperty("java.class.version").replaceAll("\\..*", ""))), access, name, signature, superName, interfaces);
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                    return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, desc, signature, exceptions)) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean itf) {
                            // This is how compilers write it since Java 11.
                            super.visitMethodInsn(version > 54 && method.equals("m") ? Opcodes.INVOKEVIRTUAL : opcode, owner, method, desc, itf);
                        }
                    };
                }
            }, 0);
            byte[] up = new AccessOpener(new HashSet<>(Arrays.asList("g/Up.m()I"))).transform(null, "g/Up", null, null, writer.toByteArray());
            Class<?> down = new ClassLoader(null) {
                @Override
                protected Class<?> findClass(String name) {
                    byte[] content = name.equals("g.Up") ? up : classes.get(name.replace('.', '/'));
                    return defineClass(name, content, 0, content.length);
                }
            }.loadClass("g.Down");
            assertEquals(1, down.getMethod("up").invoke(down.getConstructor().newInstance()));
        }
    }
}
