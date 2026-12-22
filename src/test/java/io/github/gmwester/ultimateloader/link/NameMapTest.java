package io.github.gmwester.ultimateloader.link;

import static io.github.gmwester.ultimateloader.names.Namespace.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.names.NameTable;
import io.github.gmwester.ultimateloader.names.ProguardReader;
import io.github.gmwester.ultimateloader.names.SrgReader;
import io.github.gmwester.ultimateloader.names.TinyReader;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NameMapTest {
    @TempDir Path dir;

    private static NameTable table(String version, String tiny, String mojang, String srg) throws IOException {
        NameTable t = new NameTable(McVersion.parse(version));
        TinyReader.read(new StringReader("tiny\t2\t0\tofficial\tintermediary\n" + tiny), t);
        ProguardReader.read(new StringReader(mojang), t);
        SrgReader.read(new StringReader(srg), t);
        return t;
    }

    // The same small game twice: Level, BlockPos and Player extends Entity. In the newer one every hidden name differs,
    // setBlock takes one more argument, and Player.sing is gone.
    private static NameTable older() throws IOException {
        return table("1.16.5",
                "c\ta\tclass_1\n\tm\t(Lb;)Z\tx\tmethod_1\n\tf\tI\tq\tfield_1\nc\tb\tclass_2\nc\te\tclass_3\n\tm\t()V\tt\tmethod_3\nc\tp\tclass_4\n\tm\t()V\ts\tmethod_4\n",
                "world.Level -> a:\n    int time -> q\n    boolean setBlock(core.BlockPos) -> x\ncore.BlockPos -> b:\nentity.Entity -> e:\n    void tick() -> t\n"
                        + "entity.Player -> p:\n    void sing() -> s\n    void tick() -> t\n",
                "a World\n\tx (Lb;)Z func_1_a\n\tq field_1_a\nb BlockPos\ne Entity\n\tt ()V func_3_a\np Player\n\ts ()V func_4_a\n\tt ()V func_3_a\n");
    }

    private static NameTable newer() throws IOException {
        return table("1.20.1",
                "c\tk\tclass_1\n\tm\t(Lm;I)Z\ta\tmethod_1\n\tf\tI\tb\tfield_1\nc\tm\tclass_2\nc\tn\tclass_3\n\tm\t()V\ta\tmethod_3\nc\to\tclass_4\n",
                "world.level.Level -> k:\n    int time -> b\n    boolean setBlock(core.BlockPos,int) -> a\ncore.BlockPos -> m:\nentity.Entity -> n:\n    void tick() -> a\n"
                        + "entity.Player -> o:\n    void tick() -> a\n",
                "k net/minecraft/src/C_1_\n\ta (Lm;I)Z m_1_\n\tb f_1_\nn net/minecraft/src/C_3_\n\ta ()V m_3_\no net/minecraft/src/C_4_\n\ta ()V m_3_\n");
    }

    private static String show(Target t) {
        return t == null ? "gone" : t.owner + "." + t.name + " " + t.desc;
    }

    @Test
    void fabricToFabricKeepsIdsAndNoticesNewShapes() throws IOException {
        NameMap map = new AcrossIds(older(), newer(), INTERMEDIARY);
        assertEquals("class_1", map.cls("class_1"));
        assertEquals("class_1.method_1 (Lclass_2;I)Z", show(map.method("class_1", "method_1", "(Lclass_2;)Z")));
        assertEquals("class_1.field_1 I", show(map.field("class_1", "field_1", "I")));
        assertEquals("gone", show(map.method("class_4", "method_4", "()V")));
        assertNull(map.cls("class_99"));
        assertEquals("java/lang/String", map.cls("java/lang/String"));
        assertEquals("some/Mod", map.cls("some/Mod"));
    }

    @Test
    void idsWorkFromAnyOwner() throws IOException {
        NameMap map = new AcrossIds(older(), newer(), INTERMEDIARY);
        // Player inherits tick from Entity, and mods call it on Player.
        assertEquals("class_3.method_3 ()V", show(map.method("class_4", "method_3", "()V")));
    }

    @Test
    void forgeIdsBecomeMojangNames() throws IOException {
        NameMap map = new Chain(new SameVersion(older(), SRG, INTERMEDIARY), new AcrossIds(older(), newer(), INTERMEDIARY),
                new SameVersion(newer(), INTERMEDIARY, MOJANG));
        assertEquals("world/level/Level", map.cls("World"));
        assertEquals("world/level/Level.setBlock (Lcore/BlockPos;I)Z", show(map.method("World", "func_1_a", "(LBlockPos;)Z")));
        assertEquals("world/level/Level.time I", show(map.field("World", "field_1_a", "I")));
        assertEquals("entity/Entity.tick ()V", show(map.method("Player", "func_3_a", "()V")));
        assertEquals("gone", show(map.method("Player", "func_4_a", "()V")));
    }

    @Test
    void mojangNamesNeedTheClassTree() throws IOException {
        Path game = Jars.write(dir.resolve("old.jar"), Sources.entries(Sources.compile(
                "public class a { public boolean x(b p) { return true; } public int q; }", "public class b {}",
                "public class e { public void t() {} }", "public class p extends e { public void s() {} public void t() {} }")));
        GameIndex index = new GameIndex(new io.github.gmwester.ultimateloader.game.Renamed(new JarSet(game), older(), MOJANG));
        NameMap map = new Chain(new SameVersion(older(), MOJANG, INTERMEDIARY, index), new AcrossIds(older(), newer(), INTERMEDIARY),
                new SameVersion(newer(), INTERMEDIARY, SRG));
        assertEquals("world/level/Level.m_1_ (Lcore/BlockPos;I)Z", show(map.method("world/Level", "setBlock", "(Lcore/BlockPos;)Z")));
        // Fabric's table only lists tick on Entity.
        assertEquals("entity/Entity.m_3_ ()V", show(map.method("entity/Player", "tick", "()V")));
    }

    @Test
    void whereNothingIsHiddenNamesAreCompared() {
        GameIndex x = new GameIndex(new JarSet(Jars.write(dir.resolve("x.jar"), Sources.entries(Sources.compile(
                "package a; public class Same { public int f; public void run(String s) {} public void two(int i) {} public void two(String s) {} public void gone() {} }",
                "package a; public class Moved { public Moved next() { return this; } }",
                "package a; public class Dropped { public void d() {} }",
                "package a; public class OldName { public void alpha() {} public void beta() {} public void gamma() {} public int delta; }")))));
        JarSet newJar = new JarSet(Jars.write(dir.resolve("y.jar"), Sources.entries(Sources.compile(
                "package a; public class Same { public long f; public void run(String s, int i) {} public void two(int i) {} public void two(String s, long l) {} }",
                "package b.c; public class Moved { public Moved next() { return this; } }",
                "package a; public class NewName { public void alpha() {} public void beta() {} public void gamma() {} public int delta; }"))));
        NameMap map = new AcrossNames(new JarSet(dir.resolve("x.jar")).names(), x, newJar.names(), new GameIndex(newJar));
        assertEquals("a/Same", map.cls("a/Same"));
        assertEquals("b/c/Moved", map.cls("a/Moved"));
        assertEquals("a/NewName", map.cls("a/OldName"));
        assertNull(map.cls("a/Dropped"));
        assertEquals("b/c/Moved.next ()Lb/c/Moved;", show(map.method("a/Moved", "next", "()La/Moved;")));
        assertEquals("a/Same.run (Ljava/lang/String;I)V", show(map.method("a/Same", "run", "(Ljava/lang/String;)V")));
        assertEquals("a/Same.two (I)V", show(map.method("a/Same", "two", "(I)V")));
        assertEquals("a/Same.two (Ljava/lang/String;J)V", show(map.method("a/Same", "two", "(Ljava/lang/String;)V")));
        assertEquals("a/Same.f J", show(map.field("a/Same", "f", "I")));
        assertEquals("gone", show(map.method("a/Same", "gone", "()V")));
    }
}
