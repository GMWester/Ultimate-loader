package io.github.gmwester.ultimateloader.agent;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.util.Json;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AgentTest {
    @TempDir Path temp;
    private Path game;
    private final Properties system = new Properties();

    @BeforeEach
    void setUp() throws IOException {
        game = Files.createDirectories(temp.resolve("Mein Ordner \u00fc 1").resolve(".minecraft"));
        system.setProperty("user.dir", game.toString());
        system.setProperty("java.class.path", "");
        system.setProperty("sun.java.command", "");
    }

    private static String fabric(String id, String gameVersion) {
        return "{\"id\":\"" + id + "\",\"version\":\"1\",\"depends\":{\"minecraft\":\"" + gameVersion + "\"}}";
    }

    private static TreeSet<String> names(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(f -> f.getFileName().toString()).collect(Collectors.toCollection(TreeSet::new));
        }
    }

    @Test
    void theLoaderSeesAPrivateFolderWithOnlyWhatFits() throws IOException {
        Jars.write(game.resolve("mods/good.jar"), "fabric.mod.json", fabric("good", "1.21.1"));
        Files.write(game.resolve("mods/broken.jar"), "<html>".getBytes(StandardCharsets.UTF_8));
        Files.write(game.resolve("mods/notes.txt"), "mine".getBytes(StandardCharsets.UTF_8));
        TreeSet<String> before = names(game.resolve("mods"));

        assertTrue(new Preparation(system).run("game=1.21.1,loader=fabric,loaderVersion=0.16.10,side=client"));

        Path folder = java.nio.file.Paths.get(system.getProperty(FolderRedirect.MODS));
        assertEquals("[good.jar]", names(folder).toString());
        assertEquals(folder.toString(), system.getProperty("fabric.modsFolder"));
        assertEquals(folder.toString(), system.getProperty("loader.modsDir"));
        assertEquals(before, names(game.resolve("mods")));
        Map<String, Object> report = Json.parseObject(new String(
                Files.readAllBytes(game.resolve("ultimate-loader/report.json")), StandardCharsets.UTF_8));
        assertEquals(2, ((List<?>) report.get("mods")).size());
        assertTrue(new String(Files.readAllBytes(game.resolve("ultimate-loader/report.txt")), StandardCharsets.UTF_8).contains("Left out: 1"));
    }

    @Test
    void modsRemovedByThePlayerDisappearNextTime() throws IOException {
        Path mod = Jars.write(game.resolve("mods/a.jar"), "fabric.mod.json", fabric("a", "1.21.1"));
        String args = "game=1.21.1,loader=fabric,loaderVersion=0.16.10,side=client";
        new Preparation(system).run(args);
        Files.delete(mod);
        Jars.write(game.resolve("mods/b.jar"), "fabric.mod.json", fabric("b", "1.21.1"));
        new Preparation(system).run(args);
        assertEquals("[b.jar]", names(java.nio.file.Paths.get(system.getProperty(FolderRedirect.MODS))).toString());
    }

    @Test
    void theVersionFolderOfOldForgeIsKept() throws IOException {
        Jars.write(game.resolve("mods/1.12.2/lib.jar"), "a", "x");
        Jars.write(game.resolve("mods/other/notamod.jar"), "a", "x");
        new Preparation(system).run("game=1.12.2,loader=forge,loaderVersion=14.23.5.2860,side=client");
        assertEquals("[lib.jar]", names(java.nio.file.Paths.get(system.getProperty(FolderRedirect.MODS)).resolve("1.12.2")).toString());
    }

    @Test
    void withoutALoaderNothingIsRedirected() {
        assertFalse(new Preparation(system).run(""));
        assertNull(system.getProperty(FolderRedirect.MODS));
        assertNull(system.getProperty("fabric.modsFolder"));
    }

    @Test
    void aFailureLeavesTheOriginalFolderInUse() throws IOException {
        Jars.write(game.resolve("mods/a.jar"), "fabric.mod.json", fabric("a", "1.21.1"));
        Files.write(game.resolve(".ultimate-loader"), new byte[0]); // a file where the private folder should go
        assertFalse(new Preparation(system).run("game=1.21.1,loader=fabric,loaderVersion=0.16.10,side=client"));
        assertNull(system.getProperty(FolderRedirect.MODS));
        assertNull(system.getProperty("fabric.modsFolder"));
    }

    @Test
    void aMissingModsFolderIsFine() {
        assertTrue(new Preparation(system).run("game=1.21.1,loader=fabric,loaderVersion=0.16.10,side=client"));
    }

    @Test
    void aWorldThatOpensIsNoticed() throws Exception {
        String source = "package net.minecraft.server; public class MinecraftServer { public MinecraftServer() {} }";
        byte[] before = io.github.gmwester.ultimateloader.Sources.compile(source).get("net/minecraft/server/MinecraftServer");
        byte[] after = new Watch().transform(null, "net/minecraft/server/MinecraftServer", null, null, before);
        assertNull(new Watch().transform(null, "net/minecraft/server/Other", null, null, before));
        System.clearProperty(Watch.WORLD);
        io.github.gmwester.ultimateloader.Sources.loader(java.util.Collections.singletonMap("net/minecraft/server/MinecraftServer", after))
                .loadClass("net.minecraft.server.MinecraftServer").getDeclaredConstructor().newInstance();
        assertEquals("open", System.getProperty(Watch.WORLD));
        System.clearProperty(Watch.WORLD);
    }
}
