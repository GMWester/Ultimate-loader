package io.github.gmwester.ultimateloader.agent;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import org.junit.jupiter.api.Test;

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
        // A private method that suddenly could be overridden would change how the class itself behaves.
        assertEquals("public final", Modifier.toString(e.getDeclaredMethod("m").getModifiers()));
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
}
