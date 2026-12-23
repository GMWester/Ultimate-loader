package io.github.gmwester.ultimateloader.host;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import java.io.File;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HostDetectorTest {
    @TempDir Path dir;

    private String detect(String args, String classPath, String command) {
        Properties system = new Properties();
        system.setProperty("user.dir", dir.toString());
        system.setProperty("java.class.path", classPath.replace(':', File.pathSeparatorChar));
        system.setProperty("sun.java.command", command);
        Host host = HostDetector.detect(args, system);
        return host == null ? "none" : host.toString();
    }

    @Test
    void theLauncherSaysSo() {
        assertEquals("NeoForge 21.1.268, Minecraft 1.21.1, client",
                detect("game=1.21.1,loader=neoforge,loaderVersion=21.1.268,side=client", "", "org.prismlauncher.EntryPoint"));
    }

    @Test
    void fabricClientFromItsLibraries() {
        assertEquals("Fabric 0.16.10, Minecraft 1.21.1, client", detect(null,
                "/l/net/fabricmc/fabric-loader/0.16.10/fabric-loader-0.16.10.jar:/l/net/fabricmc/intermediary/1.21.1/intermediary-1.21.1.jar",
                "net.fabricmc.loader.impl.launch.knot.KnotClient --version x"));
    }

    @Test
    void quiltWinsOverTheFabricPartsItUses() {
        assertEquals("Quilt 0.26.4, Minecraft 1.20.1, client", detect(null,
                "/l/fabric-loader-0.16.10.jar:/l/quilt-loader-0.26.4.jar:/l/intermediary-1.20.1.jar",
                "org.quiltmc.loader.impl.launch.knot.KnotClient"));
    }

    @Test
    void neoforgeAndForgeFromTheirArguments() {
        assertEquals("NeoForge 21.1.268, Minecraft 1.21.1, server", detect(null, "",
                "cpw.mods.bootstraplauncher.BootstrapLauncher --launchTarget forgeserver --fml.neoForgeVersion 21.1.268 --fml.fmlVersion 4.0.42 --fml.mcVersion 1.21.1 nogui"));
        assertEquals("Forge 47.4.0, Minecraft 1.20.1, client", detect(null, "",
                "cpw.mods.bootstraplauncher.BootstrapLauncher --launchTarget forgeclient --fml.forgeVersion 47.4.0 --fml.mcVersion 1.20.1"));
    }

    @Test
    void forgeFromTheNameOfItsJar() {
        assertEquals("Forge 14.23.5.2860, Minecraft 1.12.2, client", detect(null,
                "/l/forge-1.12.2-14.23.5.2860.jar:/l/launchwrapper-1.12.jar", "net.minecraft.launchwrapper.Launch --tweakClass x"));
        assertEquals("Forge 10.13.4.1614, Minecraft 1.7.10, server", detect(null,
                "forge-1.7.10-10.13.4.1614-1.7.10-universal.jar", "forge-1.7.10-10.13.4.1614-1.7.10-universal.jar nogui"));
        assertEquals("Forge 52.1.0, Minecraft 1.21.1, server", detect(null, "forge-1.21.1-52.1.0-shim.jar", "forge-1.21.1-52.1.0-shim.jar nogui"));
    }

    @Test
    void fabricServerStarterNamesItsVersionsInside() {
        Path jar = Jars.write(dir.resolve("server.jar"), "install.properties", "fabric-loader-version=0.16.10\ngame-version=1.20.4\n");
        assertEquals("Fabric 0.16.10, Minecraft 1.20.4, server", detect(null, jar.toString(), jar + " nogui"));
    }

    @Test
    void jarsReachedThroughTheManifestCount() {
        Path jar = Jars.write(dir.resolve("fabric-server-launch.jar"), "META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\nClass-Path: libraries/net/fabricmc/fabric-loader/0.15.0/fabric-loader-0.15.0.jar"
                        + " libraries/x/intermediary-1.16.5.jar\n\n");
        assertEquals("Fabric 0.15.0, Minecraft 1.16.5, server", detect(null, jar.toString(), jar + " nogui"));
    }

    @Test
    void gameVersionFromTheGameItself() {
        Path game = Jars.write(dir.resolve("client.jar"), "version.json", "{\"id\":\"26.4.1\",\"name\":\"26.4.1\"}");
        assertEquals("Fabric 0.19.5, Minecraft 26.4.1, client", detect(null, "/l/fabric-loader-0.19.5.jar:" + game,
                "net.fabricmc.loader.impl.launch.knot.KnotClient"));
    }

    @Test
    void jarsForgeNamesInItsOwnWaysCount() {
        Path listed = Jars.write(dir.resolve("libraries/a/listed.jar"), "a", "");
        Path shim = Jars.write(dir.resolve("forge-1.21.1-52.1.0-shim.jar"), "bootstrap-shim.list", "0123\ta:listed:1\ta/listed.jar\n");
        Properties system = new Properties();
        system.setProperty("user.dir", dir.toString());
        system.setProperty("java.class.path", shim.toString());
        system.setProperty("jdk.module.path", "libraries/m.jar");
        system.setProperty("legacyClassPath", "libraries/l1.jar" + File.pathSeparator + "libraries/l2.jar");
        Host host = HostDetector.detect(null, system);
        assertEquals(java.util.Arrays.asList(shim, listed, dir.resolve("libraries/m.jar"), dir.resolve("libraries/l1.jar"), dir.resolve("libraries/l2.jar")),
                host.classPath);
    }

    @Test
    void plainMinecraftHasNoLoader() {
        assertEquals("none", detect(null, "/l/minecraft-1.21.1-client.jar", "net.minecraft.client.main.Main"));
        assertEquals("none", detect("", "", ""));
    }
}
