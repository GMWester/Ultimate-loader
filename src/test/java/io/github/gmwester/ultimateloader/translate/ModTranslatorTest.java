package io.github.gmwester.ultimateloader.translate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.host.Side;
import io.github.gmwester.ultimateloader.link.AcrossNames;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.util.Files2;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ModTranslatorTest {
    @TempDir Path dir;
    private final Notes notes = new Notes();

    private static String text(Path jar, String entry) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            if (zip.getEntry(entry) == null) return null;
            try (InputStream in = zip.getInputStream(zip.getEntry(entry))) {
                return new String(Files2.readAll(in), StandardCharsets.UTF_8);
            }
        }
    }

    @Test
    void aWholeFabricMod() throws IOException {
        Map<String, byte[]> before = Sources.compile("package g; public class World { public int time; }");
        Map<String, byte[]> after = Sources.compile("package g.level; public class World { private int time; }");
        Path oldGame = Jars.write(dir.resolve("old.jar"), Sources.entries(before));
        Path newGame = Jars.write(dir.resolve("new.jar"), Sources.entries(after));
        byte[] library = Jars.bytes("fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"lib\",\"version\":\"1\"}", "l/L.class", Sources.compile("package l; public class L {}").get("l/L"));
        byte[] already = Jars.bytes("fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"fabric-api-base\",\"version\":\"1\"}");
        Path mod = Jars.write(dir.resolve("mod.jar"), Sources.entries(
                Sources.compile(before, "package m; public class M { public static int t(g.World w) { return w.time; } }"),
                "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"m\",\"version\":\"3\",\"depends\":{\"minecraft\":\"1.16.5\",\"fabricloader\":\">=0.9\",\"fabric\":\">=0.30\",\"fabric-textures-v0\":\"*\",\"other\":\"1.x\"},"
                        + "\"breaks\":{\"x\":\"*\"},\"entrypoints\":{\"main\":[\"m.M\"]},\"accessWidener\":\"m.aw\",\"jars\":[{\"file\":\"j/lib.jar\"},{\"file\":\"j/base.jar\"}]}",
                "m.aw", "accessWidener v1 intermediary\naccessible field g/World time I\nextendable class g/World\n",
                "META-INF/MOD.SF", "signature", "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n\nName: a\nSHA-256-Digest: x\n\n",
                "assets/m/lang/en_us.json", "{}", "j/lib.jar", library, "j/base.jar", already));
        ModFile file = ModReader.read(mod);
        ModInfo info = file.identities().get(0);
        JarSet oldJar = new JarSet(oldGame);
        JarSet newJar = new JarSet(newGame);
        NameMap names = new AcrossNames(oldJar.names(), new GameIndex(oldJar), newJar.names(), new GameIndex(newJar));
        Host host = new Host(McVersion.parse("1.21.1"), Loader.FABRIC, "0.16", Side.CLIENT, dir);
        ModTranslator translator = new ModTranslator(host, new GameIndex(newJar), java.util.Arrays.asList("fabric-api-base", "fabric"));
        Path out = dir.resolve("out.jar");
        ModTranslator.Result result = translator.translate(file, info, names, new GameIndex(oldJar), null, out, notes);

        Map<String, Object> json = Json.parseObject(text(out, "fabric.mod.json"));
        assertEquals("{fabric=*, other=*}", json.get("depends").toString());
        assertNull(json.get("breaks"));
        assertNull(json.get("accessWidener"));
        assertEquals("[{file=j/lib.jar}]", json.get("jars").toString());
        assertEquals("{main=[m.M]}", json.get("entrypoints").toString());
        assertNotNull(text(out, "assets/m/lang/en_us.json"));
        assertNull(text(out, "META-INF/MOD.SF"));
        assertFalse(text(out, "META-INF/MANIFEST.MF").contains("Digest"));
        assertNull(text(out, "j/base.jar"));
        assertTrue(result.open.contains("g/level/World.time") && result.open.contains("g/level/World"), result.open.toString());
        ModFile translated = ModReader.read(out);
        assertNull(translated.problem());
        assertEquals("m", translated.identities().get(0).id);
        assertFalse(notes.hasLosses(), notes.toString());
    }

    @Test
    void whatAnAccessWidenerAsksFor() {
        List<String> open = new java.util.ArrayList<>(AccessRules.widener("classTweaker v1 official\n# comment\ntransitive-accessible method a/B run (La/B;)V # why\n"
                + "mutable field a/B x I\naccessible class a/B$C\nnonsense\n", new NameMap() {
                    @Override
                    public String cls(String name) {
                        return name.startsWith("a/") ? "z" + name.substring(1) : name;
                    }

                    @Override
                    public io.github.gmwester.ultimateloader.link.Target method(String owner, String name, String desc) {
                        return new io.github.gmwester.ultimateloader.link.Target(cls(owner), name + "2", desc(desc));
                    }

                    @Override
                    public io.github.gmwester.ultimateloader.link.Target field(String owner, String name, String desc) {
                        return null;
                    }
                }));
        Collections.sort(open);
        assertEquals("[z/B$C, z/B.run2(Lz/B;)V]", open.toString());
    }
}
