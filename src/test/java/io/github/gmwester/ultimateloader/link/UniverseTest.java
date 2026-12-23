package io.github.gmwester.ultimateloader.link;

import static io.github.gmwester.ultimateloader.names.Namespace.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.net.Fetcher;
import io.github.gmwester.ultimateloader.net.GameFiles;
import io.github.gmwester.ultimateloader.net.MissingData;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The download sites are a local folder here, holding a tiny game in four versions. */
public class UniverseTest {
    @TempDir Path dir;
    private Universe universe;

    private void put(String path, String content) throws IOException {
        Path file = dir.resolve("site").resolve(path);
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
    }

    private void game(String version, String tiny, String mojang, String srg, String... sources) throws IOException {
        Path site = dir.resolve("site");
        Jars.write(site.resolve("game/" + version + ".jar"), Sources.entries(Sources.compile(sources)));
        String url = site.toUri().toString();
        put("info/" + version + ".json", "{\"downloads\":{\"client\":{\"url\":\"" + url + "game/" + version + ".jar\"}"
                + (mojang == null ? "" : ",\"client_mappings\":{\"url\":\"" + url + "game/" + version + ".txt\"}") + "}}");
        if (mojang != null) put("game/" + version + ".txt", mojang);
        if (tiny != null) {
            Jars.write(site.resolve("fabric/net/fabricmc/intermediary/" + version + "/intermediary-" + version + "-v2.jar"),
                    "mappings/mappings.tiny", "tiny\t2\t0\tofficial\tintermediary\n" + tiny);
        }
        if (srg != null) {
            Jars.write(site.resolve("forge/de/oceanlabs/mcp/mcp_config/" + version + "/mcp_config-" + version + ".zip"), "config/joined.tsrg", srg);
        }
    }

    @BeforeEach
    void setUp() throws IOException {
        game("1.16.5", "c\ta\tnet/minecraft/class_1\n\tm\t(I)V\tx\tmethod_1\n", "net.minecraft.World -> a:\n    void set(int) -> x\n",
                "a net/minecraft/world/World\n\tx (I)V func_1_a\n", "public class a { public void x(int i) {} }");
        game("1.20.1", "c\tk\tnet/minecraft/class_1\n\tm\t(IJ)V\ta\tmethod_1\n", "net.minecraft.world.Level -> k:\n    void set(int,long) -> a\n",
                "tsrg2 obf srg id\nk net/minecraft/src/C_1_ 1\n\ta (IJ)V m_1_ 1\n", "public class k { public void a(int i, long l) {} }");
        game("1.21.11", "c\tq\tnet/minecraft/class_1\n\tm\t(IJ)V\tb\tmethod_1\n", "net.minecraft.world.Level -> q:\n    void set(int,long) -> b\n", null,
                "public class q { public void b(int i, long l) {} }");
        game("26.1", null, null, null, "package net.minecraft.level; public class Level { public void set(int i, long l) {} }");
        String url = dir.resolve("site").toUri().toString();
        StringBuilder versions = new StringBuilder();
        for (String v : new String[] {"26.1", "1.21.11", "1.20.1", "1.16.5"}) {
            versions.append(versions.length() == 0 ? "" : ",").append("{\"id\":\"").append(v).append("\",\"url\":\"").append(url).append("info/").append(v).append(".json\"}");
        }
        put("versions.json", "{\"versions\":[" + versions + "]}");
        universe = new Universe(new GameFiles(new Fetcher(dir.resolve("cache")), url + "versions.json", url + "fabric/", url + "forge/"));
    }

    /** 1.16.5, 1.20.1, 1.21.11 and 26.1, with one class each. For other tests. */
    public static Universe fourVersions(Path dir) throws IOException {
        UniverseTest made = new UniverseTest();
        made.dir = Files.createDirectories(dir);
        made.setUp();
        return made.universe;
    }

    private String go(Loader from, String x, Loader to, String y, String owner, String name) throws IOException {
        return go(from, x, to, y, owner, name, x.equals("1.16.5") ? "(I)V" : "(IJ)V");
    }

    private String go(Loader from, String x, Loader to, String y, String owner, String name, String desc) throws IOException {
        McVersion a = McVersion.parse(x);
        McVersion b = McVersion.parse(y);
        NameMap map = universe.between(Universe.namesAtRuntime(from, a), a, Universe.namesAtRuntime(to, b), b);
        Target t = map.method(owner, name, desc);
        return t == null ? "gone" : t.toString();
    }

    @Test
    void whatEachLoaderCallsThings() {
        String[][] expected = {{"FABRIC", "1.16.5", "INTERMEDIARY"}, {"QUILT", "1.21.11", "INTERMEDIARY"}, {"FABRIC", "26.1", "MOJANG"},
                {"FORGE", "1.12.2", "SRG"}, {"FORGE", "1.20.1", "SRG"}, {"FORGE", "1.20.4", "SRG"}, {"FORGE", "1.20.6", "MOJANG"},
                {"NEOFORGE", "1.20.1", "SRG"}, {"NEOFORGE", "1.20.2", "MOJANG"}, {"NEOFORGE", "26.4.1", "MOJANG"}};
        for (String[] e : expected) {
            assertEquals(e[2], Universe.namesAtRuntime(Loader.valueOf(e[0]), McVersion.parse(e[1])).name(), e[0] + " " + e[1]);
        }
    }

    @Test
    void anyLoaderAndVersionToAnyOther() throws IOException {
        String fabric = "net/minecraft/class_1";
        assertEquals("net/minecraft/class_1.method_1(IJ)V", go(Loader.FABRIC, "1.16.5", Loader.FABRIC, "1.20.1", fabric, "method_1"));
        assertEquals("net/minecraft/world/Level.m_1_(IJ)V", go(Loader.FABRIC, "1.16.5", Loader.FORGE, "1.20.1", fabric, "method_1"));
        assertEquals("net/minecraft/world/Level.set(IJ)V", go(Loader.FABRIC, "1.16.5", Loader.NEOFORGE, "1.21.11", fabric, "method_1"));
        assertEquals("net/minecraft/world/Level.m_1_(IJ)V", go(Loader.FORGE, "1.16.5", Loader.FORGE, "1.20.1", "net/minecraft/world/World", "func_1_a"));
        assertEquals("net/minecraft/class_1.method_1(I)V", go(Loader.NEOFORGE, "1.21.11", Loader.FABRIC, "1.16.5", "net/minecraft/world/Level", "set"));
    }

    @Test
    void whatLostItsIdIsLookedForUnderMojangsName() throws IOException {
        game("1.19.2", "c\ta\tnet/minecraft/class_1\nc\tb\tnet/minecraft/class_2\n\tm\t()I\ty\tmethod_7\n\tf\tI\tw\tfield_7\n\tm\t()V\tz\tmethod_9\nc\tm\tnet/minecraft/class_5\n",
                "net.minecraft.Base -> a:\nnet.minecraft.Child -> b:\n    int roll() -> y\n    int width -> w\n    void gone() -> z\nnet.minecraft.a.Moved -> m:\n", null,
                "public class a { }", "public class b extends a { public int y() { return 1; } public int w; public void z() {} }", "public class m { }");
        // The same members, now declared by the parent, so Fabric gave them new ids. One class changed its id as well.
        game("1.20.4", "c\tk\tnet/minecraft/class_1\n\tm\t()I\tr\tmethod_8\n\tf\tI\ts\tfield_8\nc\tl\tnet/minecraft/class_2\nc\tn\tnet/minecraft/class_6\n",
                "net.minecraft.Base -> k:\n    int roll() -> r\n    int width -> s\nnet.minecraft.Child -> l:\nnet.minecraft.b.Moved -> n:\n", null,
                "public class k { public int r() { return 1; } public int s; }", "public class l extends k { }", "public class n { }");
        String url = dir.resolve("site").toUri().toString();
        put("versions.json", "{\"versions\":[{\"id\":\"1.19.2\",\"url\":\"" + url + "info/1.19.2.json\"},{\"id\":\"1.20.4\",\"url\":\"" + url + "info/1.20.4.json\"}]}");
        McVersion a = McVersion.parse("1.19.2");
        McVersion b = McVersion.parse("1.20.4");
        NameMap map = universe.between(INTERMEDIARY, a, INTERMEDIARY, b);
        assertEquals("net/minecraft/class_1.method_8()I", String.valueOf(map.method("net/minecraft/class_2", "method_7", "()I")));
        assertEquals("net/minecraft/class_1.field_8I", String.valueOf(map.field("net/minecraft/class_2", "field_7", "I")));
        assertEquals("net/minecraft/class_6", map.cls("net/minecraft/class_5"));
        assertNull(map.method("net/minecraft/class_2", "method_9", "()V"));
    }

    @Test
    void acrossTheEndOfHiddenNames() throws IOException {
        assertEquals("net/minecraft/level/Level.set(IJ)V", go(Loader.FABRIC, "1.16.5", Loader.FABRIC, "26.1", "net/minecraft/class_1", "method_1"));
        assertEquals("net/minecraft/level/Level.set(IJ)V", go(Loader.FORGE, "1.20.1", Loader.NEOFORGE, "26.1", "net/minecraft/world/Level", "m_1_"));
        assertEquals("net/minecraft/class_1.method_1(I)V", go(Loader.FABRIC, "26.1", Loader.FABRIC, "1.16.5", "net/minecraft/level/Level", "set"));
    }

    @Test
    void anUnknownVersionIsExplained() {
        MissingData e = assertThrows(MissingData.class, () -> go(Loader.FABRIC, "1.19", Loader.FABRIC, "1.20.1", "a", "b"));
        assertTrue(e.getMessage().contains("1.19"), e.getMessage());
    }
}
