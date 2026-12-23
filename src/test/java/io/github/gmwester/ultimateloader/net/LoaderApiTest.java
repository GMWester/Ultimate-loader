package io.github.gmwester.ultimateloader.net;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LoaderApiTest {
    @TempDir Path dir;

    private static String newest(Loader loader, String game, String... versions) {
        StringBuilder list = new StringBuilder();
        for (String v : versions) list.append("<version>").append(v).append("</version>\n");
        return LoaderApi.newest(list.toString(), loader, McVersion.parse(game));
    }

    @Test
    void everyLoaderCountsItsVersionsDifferently() {
        assertEquals("1.20.1-47.4.32", newest(Loader.FORGE, "1.20.1", "1.20.1-47.4.9", "1.20.1-47.4.32", "1.20.2-48.1.0", "1.20-46.0.14"));
        assertEquals("1.7.10-10.13.4.1614-1.7.10", newest(Loader.FORGE, "1.7.10", "1.7.10-10.13.2.1230", "1.7.10-10.13.4.1614-1.7.10", "1.7.2-10.12.2.1161-mc172"));
        assertEquals("1.20.1-47.1.106", newest(Loader.NEOFORGE, "1.20.1", "1.20.1-47.1.5", "1.20.1-47.1.106"));
        assertEquals("21.1.268", newest(Loader.NEOFORGE, "1.21.1", "21.0.167", "21.1.9", "21.1.268", "21.10.5"));
        assertEquals("21.0.167", newest(Loader.NEOFORGE, "1.21", "21.0.167", "21.1.9"));
        assertEquals("20.4.80-beta", newest(Loader.NEOFORGE, "1.20.4", "20.4.80-beta", "20.2.93"));
        assertEquals("26.2.0.95", newest(Loader.NEOFORGE, "26.2", "26.2.0.95", "26.2.0.9", "26.2.1.3"));
        assertEquals("26.4.1.5-beta", newest(Loader.NEOFORGE, "26.4.1", "26.4.1.5-beta", "26.4.0.2-beta"));
        assertNull(newest(Loader.FORGE, "1.20.3", "1.20.4-49.0.0"));
    }

    @Test
    void itsPartsAreListedInTheInstaller() throws Exception {
        String site = dir.toUri() + "site/";
        Path folder = dir.resolve("site/net/minecraftforge/forge");
        Files.createDirectories(folder);
        Files.write(folder.resolve("maven-metadata.xml"), "<version>1.20.1-47.4.32</version>".getBytes(StandardCharsets.UTF_8));
        Jars.write(folder.resolve("1.20.1-47.4.32/forge-1.20.1-47.4.32-universal.jar"), "a", "");
        Jars.write(folder.resolve("1.20.1-47.4.32/forge-1.20.1-47.4.32-installer.jar"), "version.json",
                "{\"libraries\":[{\"name\":\"net.minecraftforge:eventbus:6.0.5\"},{\"name\":\"net.minecraftforge:mergetool:1.1.5:api@jar\"},{\"name\":\"org.ow2.asm:asm:9.6\"},{\"name\":\"net.minecraftforge:gone:1\"}]}");
        Jars.write(dir.resolve("site/net/minecraftforge/eventbus/6.0.5/eventbus-6.0.5.jar"), "a", "");
        Jars.write(dir.resolve("site/net/minecraftforge/mergetool/1.1.5/mergetool-1.1.5-api.jar"), "a", "");
        List<Path> jars = new LoaderApi(new Fetcher(dir.resolve("cache")), site, site).jars(Loader.FORGE, McVersion.parse("1.20.1"));
        assertEquals("[forge-1.20.1-47.4.32-universal.jar, eventbus-6.0.5.jar, mergetool-1.1.5-api.jar]",
                jars.stream().map(p -> p.getFileName().toString()).collect(Collectors.toList()).toString());
    }

    /** Forge 1.17 to 1.20.4 only has the installer know some of its own parts, among them what marks a class as a mod. */
    @Test
    void someVersionsNamePartsInAnotherPlace() throws Exception {
        String site = dir.toUri() + "site/";
        Path folder = dir.resolve("site/net/minecraftforge/forge");
        Files.createDirectories(folder);
        Files.write(folder.resolve("maven-metadata.xml"), "<version>1.20.1-47.4.32</version>".getBytes(StandardCharsets.UTF_8));
        Jars.write(folder.resolve("1.20.1-47.4.32/forge-1.20.1-47.4.32-universal.jar"), "a", "");
        Jars.write(folder.resolve("1.20.1-47.4.32/forge-1.20.1-47.4.32-installer.jar"),
                "version.json", "{\"libraries\":[{\"name\":\"net.minecraftforge:eventbus:6.0.5\"}]}",
                "install_profile.json", "{\"libraries\":[{\"name\":\"net.minecraftforge:eventbus:6.0.5\"},{\"name\":\"net.minecraftforge:forge:1.20.1-47.4.32:universal\"},{\"name\":\"net.minecraftforge:fmlcore:1.20.1-47.4.32\"},"
                        + "{\"name\":\"net.minecraftforge:javafmllanguage:1.20.1-47.4.32\"}]}");
        for (String part : new String[] {"eventbus/6.0.5/eventbus-6.0.5", "fmlcore/1.20.1-47.4.32/fmlcore-1.20.1-47.4.32", "javafmllanguage/1.20.1-47.4.32/javafmllanguage-1.20.1-47.4.32"}) {
            Jars.write(dir.resolve("site/net/minecraftforge/" + part + ".jar"), "a", "");
        }
        List<Path> jars = new LoaderApi(new Fetcher(dir.resolve("cache")), site, site).jars(Loader.FORGE, McVersion.parse("1.20.1"));
        assertEquals("[forge-1.20.1-47.4.32-universal.jar, eventbus-6.0.5.jar, fmlcore-1.20.1-47.4.32.jar, javafmllanguage-1.20.1-47.4.32.jar]",
                jars.stream().map(p -> p.getFileName().toString()).collect(Collectors.toList()).toString());
    }

    @Test
    void theFirstNeoForgeCutItselfIntoMoreFiles() throws Exception {
        String site = dir.toUri() + "site/";
        Path folder = dir.resolve("site/net/neoforged/forge");
        Files.createDirectories(folder);
        Files.write(folder.resolve("maven-metadata.xml"), "<version>1.20.1-47.1.106</version>".getBytes(StandardCharsets.UTF_8));
        Jars.write(folder.resolve("1.20.1-47.1.106/forge-1.20.1-47.1.106-universal.jar"), "a", "");
        StringBuilder all = new StringBuilder();
        for (String part : new String[] {"loader", "earlydisplay", "events", "core", "language-java"}) {
            all.append(all.length() == 0 ? "" : ",").append("{\"name\":\"net.neoforged.fancymodloader:").append(part).append(":47.2.2\"}");
            Jars.write(dir.resolve("site/net/neoforged/fancymodloader/" + part + "/47.2.2/" + part + "-47.2.2.jar"), "a", "");
        }
        Jars.write(folder.resolve("1.20.1-47.1.106/forge-1.20.1-47.1.106-installer.jar"), "version.json", "{\"libraries\":[" + all + "]}");
        List<Path> jars = new LoaderApi(new Fetcher(dir.resolve("cache")), site, site).jars(Loader.NEOFORGE, McVersion.parse("1.20.1"));
        assertEquals("[forge-1.20.1-47.1.106-universal.jar, loader-47.2.2.jar, events-47.2.2.jar, core-47.2.2.jar, language-java-47.2.2.jar]",
                jars.stream().map(p -> p.getFileName().toString()).collect(Collectors.toList()).toString());
    }

    @Test
    void oldForgeIsOneFile() throws Exception {
        String site = dir.toUri() + "site/";
        Path folder = dir.resolve("site/net/minecraftforge/forge");
        Files.createDirectories(folder);
        Files.write(folder.resolve("maven-metadata.xml"), "<version>1.12.2-14.23.5.2860</version>".getBytes(StandardCharsets.UTF_8));
        Jars.write(folder.resolve("1.12.2-14.23.5.2860/forge-1.12.2-14.23.5.2860-universal.jar"), "a", "");
        assertEquals(1, new LoaderApi(new Fetcher(dir.resolve("cache")), site, site).jars(Loader.FORGE, McVersion.parse("1.12.2")).size());
    }
}
