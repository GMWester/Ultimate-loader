package io.github.gmwester.ultimateloader.net;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.util.Files2;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ForgeFabricApiTest {
    @TempDir Path dir;

    private String entry(String type, String loader, String game, Path file) throws Exception {
        return "{\"version_type\":\"" + type + "\",\"loaders\":[\"" + loader + "\"],\"game_versions\":[\"" + game + "\"],\"files\":[{\"primary\":true,\"filename\":\"" + file.getFileName()
                + "\",\"url\":\"" + file.toUri() + "\",\"hashes\":{\"sha1\":\"" + Files2.hash("SHA-1", file) + "\"}}]}";
    }

    @Test
    void comesWithoutItsOwnCopyOfFabricsLoader() throws Exception {
        String nested = "{\"jars\":[{\"identifier\":{\"group\":\"org.sinytra\",\"artifact\":\"forgified-fabric-loader\"},\"path\":\"META-INF/jars/loader.jar\"},"
                + "{\"identifier\":{\"group\":\"x\",\"artifact\":\"fabric-resource-loader-v0\"},\"path\":\"META-INF/jars/rest.jar\"}]}";
        Path newest = Jars.write(dir.resolve("site/api-3.jar"), "a", "beta");
        Path good = Jars.write(dir.resolve("site/api-2.jar"), "META-INF/neoforge.mods.toml", "modLoader=\"javafml\"\n[[mods]]\nmodId=\"fabric_api\"\nversion=\"2\"\n",
                "META-INF/jarjar/metadata.json", nested, "META-INF/jars/loader.jar", Jars.bytes("a", ""), "META-INF/jars/rest.jar", Jars.bytes("b", ""));
        Path list = Files.write(dir.resolve("site/versions.json"), ("[" + entry("beta", "neoforge", "1.21.1", newest) + "," + entry("release", "neoforge", "1.21.1", good) + ","
                + entry("release", "forge", "1.20.1", newest) + "]").getBytes(StandardCharsets.UTF_8));
        ForgeFabricApi api = new ForgeFabricApi(new Fetcher(dir.resolve("cache")), list.toUri().toString());
        Path file = api.forHost(McVersion.parse("1.21.1"), Loader.NEOFORGE);
        ModInfo mod = ModReader.read(file).identities().get(0);
        assertEquals("fabric_api [META-INF/jars/rest.jar]", mod.id + " " + mod.nestedJars);
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file.toFile())) {
            assertNull(zip.getEntry("META-INF/jars/loader.jar"));
            assertNotNull(zip.getEntry("META-INF/jars/rest.jar"));
        }
        assertEquals(file, api.forHost(McVersion.parse("1.21.1"), Loader.NEOFORGE));
        assertNull(api.forHost(McVersion.parse("1.21.4"), Loader.NEOFORGE));
        assertNull(api.forHost(McVersion.parse("1.21.1"), Loader.FORGE));
    }
}
