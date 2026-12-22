package io.github.gmwester.ultimateloader.game;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.names.NameTable;
import io.github.gmwester.ultimateloader.names.Namespace;
import io.github.gmwester.ultimateloader.names.TinyReader;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GameIndexTest {
    @TempDir Path dir;

    /** A scrambled game: a = Entity, b = Player extends Entity, c = Ticking (interface). */
    private Path game() {
        return Jars.write(dir.resolve("game.jar"), Sources.entries(Sources.compile(
                "public interface c { void a(); default int z(a x) { return 1; } }",
                "public class a implements c { protected int d; public void a() {} public static a a(b other) { return other; } private void p() {} }",
                "public class b extends a { public void a() {} public java.util.List e; }",
                "public abstract class e extends java.util.AbstractList<String> { }")));
    }

    private static NameTable names() throws IOException {
        NameTable table = new NameTable(McVersion.parse("1.20.1"));
        TinyReader.read(new StringReader("tiny\t2\t0\tofficial\tintermediary\n"
                + "c\ta\tnet/minecraft/class_1\n\tf\tI\td\tfield_4\n\tm\t(Lb;)La;\ta\tmethod_5\n\tm\t()V\tp\tmethod_7\n"
                + "c\tb\tnet/minecraft/class_2\n\tf\tLjava/util/List;\te\tfield_8\n"
                + "c\tc\tnet/minecraft/class_3\n\tm\t()V\ta\tmethod_6\n\tm\t(La;)I\tz\tmethod_9\n"
                + "c\te\tnet/minecraft/class_10\n"), table);
        return table;
    }

    @Test
    void findsMembersThroughParentsAndInterfaces() {
        GameIndex index = new GameIndex(new JarSet(game()));
        assertEquals("b", index.method("b", "a", "()V").owner.name);
        assertEquals("a", index.method("b", "a", "(Lb;)La;").owner.name);
        assertEquals("c", index.method("b", "z", "(La;)I").owner.name);
        assertEquals("a", index.field("b", "d", "I").owner.name);
        assertTrue(index.method("a", "a", "(Lb;)La;").isStatic());
        assertNull(index.method("b", "gone", "()V"));
        assertNull(index.get("nothing"));
        assertTrue(index.isKind("b", "c"));
        assertFalse(index.isKind("a", "b"));
    }

    @Test
    void knowsJavasOwnClassesToo() {
        GameIndex index = new GameIndex(new JarSet(game()));
        assertNotNull(index.method("e", "size", "()I"));
        assertNotNull(index.method("b", "hashCode", "()I"));
        assertTrue(index.isKind("e", "java/util/Collection"));
    }

    @Test
    void canBeReadInAnotherSetOfNames() throws IOException {
        GameIndex index = new GameIndex(new Renamed(new JarSet(game()), names(), Namespace.INTERMEDIARY));
        assertNull(index.get("a"));
        ClassInfo player = index.get("net/minecraft/class_2");
        assertEquals("net/minecraft/class_1", player.superName);
        assertNotNull(index.field("net/minecraft/class_2", "field_4", "I"));
        assertNotNull(index.method("net/minecraft/class_2", "method_5", "(Lnet/minecraft/class_2;)Lnet/minecraft/class_1;"));
        assertEquals("net/minecraft/class_3", index.method("net/minecraft/class_2", "method_9", "(Lnet/minecraft/class_1;)I").owner.name);
    }

    @Test
    void anOverrideSharesTheIdOfWhatItOverrides() throws IOException {
        GameIndex index = new GameIndex(new Renamed(new JarSet(game()), names(), Namespace.INTERMEDIARY));
        // The table lists a()V only for the interface, yet all three classes declare it.
        assertEquals("net/minecraft/class_2", index.method("net/minecraft/class_2", "method_6", "()V").owner.name);
        assertEquals("net/minecraft/class_1", index.method("net/minecraft/class_1", "method_6", "()V").owner.name);
    }

    @Test
    void listsEveryClassByName() throws IOException {
        assertEquals("[a, b, c, e]", new java.util.TreeSet<>(new JarSet(game()).names()).toString());
        assertTrue(new Renamed(new JarSet(game()), names(), Namespace.INTERMEDIARY).names().contains("net/minecraft/class_10"));
    }
}
