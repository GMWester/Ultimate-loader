package io.github.gmwester.ultimateloader.net;

import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.util.Files2;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Forge and NeoForge as mods of a version were built against them. Only looked at, never run. */
public final class LoaderApi {
    private static final Pattern VERSION = Pattern.compile("<version>([^<]+)</version>");
    /** What mods touch, as opposed to what starts the game. */
    private static final Pattern PARTS = Pattern.compile("(?:net\\.minecraftforge|net\\.neoforged|net\\.neoforged\\.fancymodloader):"
            + "(?:eventbus|bus|forgespi|spi|fmlcore|fmlloader|loader|core|events|javafmllanguage|language-java|mergetool|mergetool-api):.*");

    private final Fetcher fetcher;
    private final String forge;
    private final String neoforge;

    public LoaderApi(Fetcher fetcher) {
        this(fetcher, "https://maven.minecraftforge.net/", "https://maven.neoforged.net/releases/");
    }

    LoaderApi(Fetcher fetcher, String forge, String neoforge) {
        this.fetcher = fetcher;
        this.forge = forge;
        this.neoforge = neoforge;
    }

    public List<Path> jars(Loader loader, McVersion game) throws MissingData {
        boolean neo = loader == Loader.NEOFORGE;
        String site = neo ? neoforge : forge;
        // NeoForge went by Forge's name for its first version.
        String artifact = neo && !game.equals(McVersion.parse("1.20.1")) ? "neoforge" : "forge";
        String folder = site + (neo ? "net/neoforged/" : "net/minecraftforge/") + artifact + "/";
        String what = loader.title + " for Minecraft " + game;
        Path list = fetcher.recent(folder + "maven-metadata.xml", "loaders/" + (neo ? "neo-" : "") + artifact + "-versions.xml", "the list of " + loader.title + " versions");
        String version;
        try {
            version = newest(new String(Files.readAllBytes(list), StandardCharsets.UTF_8), loader, game);
        } catch (IOException e) {
            throw new MissingData("The list of " + loader.title + " versions could not be read (" + e.getMessage() + ").", e);
        }
        if (version == null) throw new MissingData("There is no " + what + ".", null);
        List<Path> jars = new ArrayList<>();
        String name = artifact + "-" + version;
        jars.add(fetcher.get(folder + version + "/" + name + "-universal.jar", null, "loaders/" + name + "-universal.jar", what));
        if (game.before("1.13")) return jars;
        Path installer = fetcher.get(folder + version + "/" + name + "-installer.jar", null, "loaders/" + name + "-installer.jar", what);
        for (String part : parts(installer, what)) {
            String[] c = part.split(":");
            String file = c[1] + "-" + c[2] + (c.length > 3 ? "-" + c[3] : "") + ".jar";
            try {
                jars.add(fetcher.get(site + c[0].replace('.', '/') + "/" + c[1] + "/" + c[2] + "/" + file, null, "loaders/" + file, what));
            } catch (MissingData e) {
                // Less is known about what the mod uses then, but most still is.
            }
        }
        return jars;
    }

    private static Set<String> parts(Path installer, String what) throws MissingData {
        Set<String> parts = new LinkedHashSet<>();
        try (ZipFile zip = new ZipFile(installer.toFile())) {
            // Forge 1.17 to 1.20.4 finds some of its own files without having them in the first list.
            for (String file : new String[] {"version.json", "install_profile.json"}) {
                ZipEntry entry = zip.getEntry(file);
                if (entry == null && !file.equals("version.json")) continue;
                try (InputStream in = zip.getInputStream(entry)) {
                    Object libraries = Json.parseObject(new String(Files2.readAll(in), StandardCharsets.UTF_8)).get("libraries");
                    for (Object library : libraries instanceof List ? (List<?>) libraries : Collections.emptyList()) {
                        String name = String.valueOf(((Map<?, ?>) library).get("name")).replaceAll("@jar$", "");
                        if (PARTS.matcher(name).matches()) parts.add(name);
                    }
                }
            }
            return parts;
        } catch (IOException | RuntimeException e) {
            throw new MissingData("The installer of " + what + " could not be read (" + e.getMessage() + ").", e);
        }
    }

    static String newest(String list, Loader loader, McVersion game) {
        String start;
        if (loader == Loader.FORGE || game.equals(McVersion.parse("1.20.1"))) {
            start = game + "-";
        } else {
            // 1.21.1 is 21.1, 1.21 is 21.0, 26.2 is 26.2.0 and 26.4.1 is 26.4.1.
            String[] p = game.toString().split("\\.");
            start = p[0].equals("1") ? p[1] + "." + (p.length > 2 ? p[2] : "0") + "." : p[0] + "." + p[1] + "." + (p.length > 2 ? p[2] : "0") + ".";
        }
        String best = null;
        McVersion bestBuild = null;
        Matcher m = VERSION.matcher(list);
        while (m.find()) {
            String version = m.group(1);
            if (!version.startsWith(start)) continue;
            McVersion build = McVersion.parse(version.substring(start.length()).replaceAll("[-+].*", ""));
            if (build == null || bestBuild != null && build.compareTo(bestBuild) < 0) continue;
            best = version;
            bestBuild = build;
        }
        return best;
    }
}
