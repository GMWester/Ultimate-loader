package io.github.gmwester.ultimateloader.net;

import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fetches the build of Fabric API for a game version from Fabric itself. Most Fabric mods need it. */
public final class FabricApi {
    private static final Pattern VERSION = Pattern.compile("<version>([^<]+)</version>");

    /** The version of Fabric's loader whose public part is used where Fabric mods run without Fabric. */
    public static final String LOADER = "0.20.1";

    private final Fetcher fetcher;
    private final String site;

    public FabricApi(Fetcher fetcher) {
        this(fetcher, "https://maven.fabricmc.net/");
    }

    FabricApi(Fetcher fetcher, String site) {
        this.fetcher = fetcher;
        this.site = site;
    }

    public Path loader() throws MissingData {
        String file = "fabric-loader-" + LOADER + ".jar";
        return fetcher.get(site + "net/fabricmc/fabric-loader/" + LOADER + "/" + file, null, "fabric-loader/" + file, "Fabric Loader");
    }

    public Path forGame(McVersion game) throws MissingData {
        String folder = site + "net/fabricmc/fabric-api/fabric-api/";
        Path list = fetcher.recent(folder + "maven-metadata.xml", "fabric-api/versions.xml", "the list of Fabric API versions");
        String best;
        try {
            best = newest(new String(Files.readAllBytes(list), StandardCharsets.UTF_8), game);
        } catch (IOException e) {
            throw new MissingData("The list of Fabric API versions could not be read (" + e.getMessage() + ").", e);
        }
        if (best == null) throw new MissingData("There is no Fabric API for Minecraft " + game + ".", null);
        String file = "fabric-api-" + best + ".jar";
        return fetcher.get(folder + best + "/" + file, null, "fabric-api/" + file, "Fabric API for Minecraft " + game);
    }

    /** Builds are named after the game they are for: {@code 0.116.19+1.21.1}, and early on {@code 0.28.5+1.14}. */
    static String newest(String list, McVersion game) {
        String best = null;
        McVersion bestBuild = null;
        boolean bestExact = false;
        String family = game.toString().replaceAll("^(\\d+\\.\\d+).*", "$1");
        Matcher m = VERSION.matcher(list);
        while (m.find()) {
            String version = m.group(1);
            int plus = version.indexOf('+');
            if (plus < 0) continue;
            String made = version.substring(plus + 1).replaceFirst("^build\\.\\d+-", "");
            boolean exact = game.equals(McVersion.parse(made));
            if (!exact && !made.equals(family)) continue;
            McVersion build = McVersion.parse(version.substring(0, plus));
            if (build == null || best != null && (bestExact && !exact || bestExact == exact && build.compareTo(bestBuild) < 0)) continue;
            best = version;
            bestBuild = build;
            bestExact = exact;
        }
        return best;
    }
}
