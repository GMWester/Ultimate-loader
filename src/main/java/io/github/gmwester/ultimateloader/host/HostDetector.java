package io.github.gmwester.ultimateloader.host;

import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.util.Files2;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Works out which game and loader this Java process is about to start. The launcher says so outright.
 * Elsewhere it is read from the command line and the class path, which every loader fills in its own way.
 */
public final class HostDetector {
    private static final Pattern ARGUMENT = Pattern.compile("--fml\\.(\\w+)[ =](\\S+)");
    private static final Pattern FABRIC = Pattern.compile("fabric-loader-(\\d.*)\\.jar");
    private static final Pattern QUILT = Pattern.compile("quilt-loader-(\\d.*)\\.jar");
    private static final Pattern NAMES = Pattern.compile("(?:intermediary|hashed)-(\\d.*)\\.jar");
    private static final Pattern FORGE = Pattern.compile(
            "(?:minecraft)?forge-(\\d+(?:\\.\\d+)+(?:-pre\\d+)?)-(\\d+(?:\\.\\d+)+(?:-beta\\d*)?)(?:-.*)?\\.jar");
    private static final Pattern NEOFORGE = Pattern.compile("neoforge-(\\d.*?)(?:-(?:universal|client|server).*)?\\.jar");

    private HostDetector() {}

    /** Returns null when there is no mod loader to work with. */
    public static Host detect(String agentArgs, Properties system) {
        Map<String, String> said = new HashMap<>();
        for (String part : (agentArgs == null ? "" : agentArgs).split(",")) {
            int equals = part.indexOf('=');
            if (equals > 0) said.put(part.substring(0, equals).trim(), part.substring(equals + 1).trim());
        }
        String command = system.getProperty("sun.java.command", "");
        Path gameDir = Paths.get(said.containsKey("gameDir") ? said.get("gameDir") : system.getProperty("user.dir", "."));
        List<Path> jars = classPath(system.getProperty("java.class.path", ""), gameDir);
        // Forge and NeoForge have more ways to say where their jars are.
        for (String more : new String[] {"jdk.module.path", "legacyClassPath"}) {
            for (Path jar : classPath(system.getProperty(more, ""), gameDir)) {
                if (!jars.contains(jar)) jars.add(jar);
            }
        }

        Loader loader = Loader.named(said.get("loader"));
        String loaderVersion = said.get("loaderVersion");
        McVersion game = McVersion.parse(said.get("game"));

        Matcher argument = ARGUMENT.matcher(command);
        while (argument.find()) {
            String name = argument.group(1);
            if (name.equals("mcVersion") && game == null) {
                game = McVersion.parse(argument.group(2));
            } else if (loader == null && (name.equals("neoForgeVersion") || name.equals("forgeVersion"))) {
                loader = name.equals("forgeVersion") ? Loader.FORGE : Loader.NEOFORGE;
                loaderVersion = argument.group(2);
            }
        }
        boolean fabricStarter = false;
        for (Path jar : jars) {
            String name = jar.getFileName() == null ? "" : jar.getFileName().toString();
            Matcher m;
            if ((loader == null || loader == Loader.FABRIC && said.get("loader") == null) && (m = QUILT.matcher(name)).matches()) {
                loader = Loader.QUILT;
                loaderVersion = m.group(1);
            } else if (loader == null && (m = FABRIC.matcher(name)).matches()) {
                loader = Loader.FABRIC;
                loaderVersion = m.group(1);
            } else if (loader == null && (m = NEOFORGE.matcher(name)).matches()) {
                loader = Loader.NEOFORGE;
                loaderVersion = m.group(1);
            } else if (loader == null && (m = FORGE.matcher(name)).matches()) {
                loader = Loader.FORGE;
                loaderVersion = m.group(2);
                if (game == null) game = McVersion.parse(m.group(1));
            }
            if (game == null && (m = NAMES.matcher(name)).matches()) game = McVersion.parse(m.group(1));
        }
        for (Path jar : jars) {
            if (loader != null && game != null) break;
            if (!Files.isRegularFile(jar)) continue;
            Properties install = readProperties(jar, "install.properties");
            if (loader == null && install.containsKey("fabric-loader-version")) {
                loader = Loader.FABRIC;
                loaderVersion = install.getProperty("fabric-loader-version");
                fabricStarter = true;
            }
            if (game == null && install.containsKey("game-version")) game = McVersion.parse(install.getProperty("game-version"));
            if (game == null) game = versionInside(jar);
        }
        if (loader == null || game == null) {
            return null;
        }
        return new Host(game, loader, loaderVersion == null ? "" : loaderVersion, side(said.get("side"), command, fabricStarter), gameDir, jars);
    }

    private static Side side(String said, String command, boolean serverStarter) {
        if (said != null) return said.equalsIgnoreCase("server") ? Side.SERVER : Side.CLIENT;
        String main = command.toLowerCase(java.util.Locale.ROOT);
        if (main.contains("client")) return Side.CLIENT;
        boolean server = serverStarter || main.contains("server") || main.contains("nogui") || main.split(" ")[0].endsWith(".jar");
        return server ? Side.SERVER : Side.CLIENT;
    }

    /** The jars on the class path, and those they pull in through their manifests. */
    private static List<Path> classPath(String text, Path gameDir) {
        List<Path> jars = new ArrayList<>();
        for (String part : text.split(Pattern.quote(File.pathSeparator))) {
            if (part.isEmpty()) continue;
            Path jar;
            try {
                jar = gameDir.resolve(part);
            } catch (java.nio.file.InvalidPathException e) {
                continue;
            }
            jars.add(jar);
            if (!Files.isRegularFile(jar)) continue;
            addListed(jar, jars);
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                ZipEntry entry = zip.getEntry("META-INF/MANIFEST.MF");
                if (entry == null) continue;
                String more;
                try (InputStream in = zip.getInputStream(entry)) {
                    more = new Manifest(in).getMainAttributes().getValue("Class-Path");
                }
                if (more == null) continue;
                for (String other : more.trim().split("\\s+")) {
                    Path folder = jar.toAbsolutePath().getParent();
                    if (!other.contains(":")) jars.add(folder.resolve(other));
                }
            } catch (IOException | RuntimeException e) {
                // Not a jar we can look into. Java itself will complain if it matters.
            }
        }
        return jars;
    }

    /** Newer Forge servers start from a small jar with a list of the others in it. */
    private static void addListed(Path jar, List<Path> jars) {
        try {
            String list = read(jar, "bootstrap-shim.list");
            if (list == null) return;
            for (String line : list.split("\\R")) {
                String[] parts = line.split("\t");
                if (parts.length == 3) jars.add(jar.resolveSibling("libraries").resolve(parts[2]));
            }
        } catch (IOException | RuntimeException e) {
            // Then they stay unknown.
        }
    }

    private static Properties readProperties(Path jar, String name) {
        Properties properties = new Properties();
        try {
            String text = read(jar, name);
            if (text != null) properties.load(new StringReader(text));
        } catch (IOException | RuntimeException e) {
            // Same as not being there.
        }
        return properties;
    }

    /** Minecraft carries its own version since 1.14. */
    private static McVersion versionInside(Path jar) {
        try {
            String text = read(jar, "version.json");
            if (text == null) return null;
            Object id = Json.parseObject(text).get("id");
            return id == null ? null : McVersion.parse(id.toString().split(" ")[0]);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String read(Path jar, String name) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(name);
            if (entry == null) return null;
            try (InputStream in = zip.getInputStream(entry)) {
                return new String(Files2.readAll(in), StandardCharsets.UTF_8);
            }
        }
    }
}
