package io.github.gmwester.ultimateloader.host;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.nio.file.Path;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HostClassesTest {
    @TempDir Path dir;

    private void jar(String path, String... sources) {
        Jars.write(dir.resolve("libraries").resolve(path), Sources.entries(Sources.compile(sources)));
    }

    private GameIndex index(String game, Loader loader, String version, Side side, String known) throws Exception {
        Host host = new Host(McVersion.parse(game), loader, version, side, dir, Collections.singletonList(dir.resolve("libraries").resolve(known)));
        // Without a universe, asking Mojang for the game would fail.
        return HostClasses.of(host, null, Collections.<Path>emptyList());
    }

    @Test
    void neoforgeKeepsWhatItChangedApartFromTheRest() throws Exception {
        jar("net/neoforged/neoforge/21.1.268/neoforge-21.1.268-server.jar", "package net.minecraft; public class Item { public int patched; }");
        jar("net/neoforged/neoforge/21.1.268/neoforge-21.1.268-client.jar", "package net.minecraft; public class Item { public int wrongSide; }");
        jar("net/neoforged/neoforge/21.1.268/neoforge-21.1.268-universal.jar", "package net.neoforged; public class Hooks { }");
        jar("net/neoforged/neoforge/21.0.1/neoforge-21.0.1-server.jar", "package net.minecraft; public class Item { public int otherVersion; }");
        jar("net/minecraft/server/1.21.1-20240808.144430/server-1.21.1-20240808.144430-srg.jar",
                "package net.minecraft; public class Item { }", "package net.minecraft; public class Block { }");
        jar("net/minecraft/server/1.21.1/server-1.21.1.jar", "package a; public class Wrapper { }");
        jar("cpw/mods/x.jar", "package lib; public class Json { }");
        GameIndex index = index("1.21.1", Loader.NEOFORGE, "21.1.268", Side.SERVER, "cpw/mods/x.jar");
        assertTrue(index.get("net/minecraft/Item").fields.containsKey("patched"));
        assertNotNull(index.get("net/minecraft/Block"));
        assertNotNull(index.get("net/neoforged/Hooks"));
        assertNull(index.get("a/Wrapper"));
        // Mixins only reach the game and the mods there.
        assertTrue(index.isFixed("lib/Json"));
        assertFalse(index.isFixed("net/minecraft/Block") || index.isFixed("net/neoforged/Hooks"));
    }

    @Test
    void newerNeoforgeHasTheWholeGameInOneFile() throws Exception {
        jar("net/neoforged/minecraft-client-patched/26.4.1.5-beta/minecraft-client-patched-26.4.1.5-beta.jar", "package net.minecraft; public class Item { public int patched; }");
        assertTrue(index("26.4.1", Loader.NEOFORGE, "26.4.1.5-beta", Side.CLIENT, "net/neoforged/x.jar").get("net/minecraft/Item").fields.containsKey("patched"));
    }

    @Test
    void forgeNamesTheGameVersionToo() throws Exception {
        jar("net/minecraftforge/forge/1.20.1-47.4.32/forge-1.20.1-47.4.32-client.jar", "package net.minecraft; public class Item { public int patched; }");
        jar("net/minecraft/client/1.20.1-20230612.114412/client-1.20.1-20230612.114412-srg.jar", "package net.minecraft; public class Block { }");
        GameIndex index = index("1.20.1", Loader.FORGE, "47.4.32", Side.CLIENT, "net/minecraftforge/x.jar");
        assertTrue(index.get("net/minecraft/Item").fields.containsKey("patched"));
        assertNotNull(index.get("net/minecraft/Block"));
    }
}
