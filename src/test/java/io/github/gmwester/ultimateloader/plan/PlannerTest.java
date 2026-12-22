package io.github.gmwester.ultimateloader.plan;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.host.Side;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlannerTest {
    @TempDir Path dir;
    private final List<ModFile> files = new ArrayList<>();

    private void add(String name, Object... entries) {
        files.add(ModReader.read(Jars.write(dir.resolve(name), entries)));
    }

    private static String fabric(String id, String version, String game) {
        return "{\"id\":\"" + id + "\",\"version\":\"" + version + "\",\"depends\":{\"minecraft\":\"" + game + "\"}}";
    }

    private static String forge(String id, String loader, String game) {
        return "modLoader=\"javafml\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"1\"\n[[dependencies." + id + "]]\nmodId=\"" + loader
                + "\"\n[[dependencies." + id + "]]\nmodId=\"minecraft\"\nversionRange=\"" + game + "\"\n";
    }

    private String plan(Loader loader, String game) {
        Host host = new Host(McVersion.parse(game), loader, "1", Side.CLIENT, dir);
        StringBuilder text = new StringBuilder();
        for (Decision d : Planner.plan(host, files)) {
            text.append(d.file().fileName()).append(' ').append(d.route());
            if (d.route() == Route.TRANSLATE) text.append(" from ").append(d.mod().loader.title).append(' ').append(d.madeFor());
            text.append('\n');
        }
        return text.toString();
    }

    @Test
    void sameLoaderAndVersionRunsAsIs() {
        add("a.jar", "fabric.mod.json", fabric("a", "1", "1.21.1"));
        assertEquals("a.jar NATIVE\n", plan(Loader.FABRIC, "1.21.1"));
        assertEquals("a.jar NATIVE\n", plan(Loader.QUILT, "1.21.1"));
    }

    @Test
    void anythingElseIsTranslatedFromTheClosestVersionItSupports() {
        add("a.jar", "fabric.mod.json", fabric("a", "1", ">=1.16.2 <1.17"));
        assertEquals("a.jar TRANSLATE from Fabric 1.16.5\n", plan(Loader.FABRIC, "1.21.1"));
        assertEquals("a.jar TRANSLATE from Fabric 1.16.2\n", plan(Loader.FABRIC, "1.14.4"));
        assertEquals("a.jar TRANSLATE from Fabric 1.16.4\n", plan(Loader.FORGE, "1.16.4"));
    }

    @Test
    void multiLoaderFileUsesThePartMadeForTheHost() {
        add("m.jar", "fabric.mod.json", fabric("m", "1", "1.21.1"), "META-INF/neoforge.mods.toml", forge("m", "neoforge", "[1.21.1]"));
        assertEquals("m.jar NATIVE\n", plan(Loader.NEOFORGE, "1.21.1"));
        assertEquals("m.jar NATIVE\n", plan(Loader.FABRIC, "1.21.1"));
    }

    @Test
    void multiLoaderFilePrefersTheSameFamilyWhenNothingFits() {
        add("m.jar", "fabric.mod.json", fabric("m", "1", "1.20.1"), "META-INF/mods.toml", forge("m", "forge", "[1.20.1]"));
        assertEquals("m.jar TRANSLATE from Forge 1.20.1\n", plan(Loader.NEOFORGE, "1.21.1"));
        assertEquals("m.jar TRANSLATE from Fabric 1.20.1\n", plan(Loader.QUILT, "1.21.1"));
    }

    @Test
    void forgeAndNeoForgeWereTheSameThingOn1201() {
        add("a.jar", "META-INF/mods.toml", forge("a", "forge", "[1.20.1]"));
        assertEquals("a.jar NATIVE\n", plan(Loader.NEOFORGE, "1.20.1"));
        assertEquals("a.jar TRANSLATE from Forge 1.20.1\n", plan(Loader.NEOFORGE, "1.20.2"));
    }

    @Test
    void theSameModTwiceKeepsTheBetterMatch() {
        add("a-fabric.jar", "fabric.mod.json", fabric("a", "2", "1.21.1"));
        add("a-forge.jar", "META-INF/neoforge.mods.toml", forge("a", "neoforge", "[1.21.1]"));
        assertEquals("a-fabric.jar SKIP\na-forge.jar NATIVE\n", plan(Loader.NEOFORGE, "1.21.1"));
        assertEquals("a-fabric.jar NATIVE\na-forge.jar SKIP\n", plan(Loader.FABRIC, "1.21.1"));
        Host host = new Host(McVersion.parse("1.21.1"), Loader.FABRIC, "1", Side.CLIENT, dir);
        assertEquals("a-fabric.jar is a better match for this game and provides the same mod.", Planner.plan(host, files).get(1).reason());
    }

    @Test
    void twoNativeVersionsOfOneModAreLeftToTheLoader() {
        add("a-1.jar", "fabric.mod.json", fabric("a", "1", "1.21.1"));
        add("a-2.jar", "fabric.mod.json", fabric("a", "2", "1.21.1"));
        assertEquals("a-1.jar NATIVE\na-2.jar NATIVE\n", plan(Loader.FABRIC, "1.21.1"));
    }

    @Test
    void brokenFilesAreLeftOutAndLibrariesPassThrough() {
        files.add(ModReader.read(dir.resolve("missing.jar")));
        add("lib.jar", "a.txt", "x");
        assertEquals("missing.jar SKIP\nlib.jar NATIVE\n", plan(Loader.FORGE, "1.20.1"));
    }

    @Test
    void forgeModsNeedAForgeBase() {
        add("a.jar", "META-INF/mods.toml", forge("a", "forge", "[1.20.1]"));
        assertEquals("a.jar SKIP\n", plan(Loader.FABRIC, "1.20.1"));
        Host host = new Host(McVersion.parse("1.20.1"), Loader.FABRIC, "1", Side.CLIENT, dir);
        assertEquals("This is a Forge mod and it needs the changes Forge makes to the game. Switch this instance to Forge or NeoForge to use it.",
                Planner.plan(host, files).get(0).reason());
    }
}
