package io.github.gmwester.ultimateloader.net;

import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Builds of a mod that its authors have published on Modrinth. */
public final class Published {
    /** A file and where it comes from. */
    static final class Build {
        final String name;
        final String address;
        final String sha1;

        Build(String name, String address, String sha1) {
            this.name = name;
            this.address = address;
            this.sha1 = sha1;
        }
    }

    private static final String FILES = "https://cdn.modrinth.com/";

    private final Fetcher fetcher;

    public Published(Fetcher fetcher) {
        this.fetcher = fetcher;
    }

    /** The newest build of a project for exactly this game and loader. */
    public Path forGame(String project, Loader loader, McVersion game) throws MissingData {
        String what = project + " for " + loader.title + ", Minecraft " + game;
        String kind = loader.name().toLowerCase(java.util.Locale.ROOT);
        String address = "https://api.modrinth.com/v2/project/" + project + "/version?loaders=%5B%22" + kind + "%22%5D&game_versions=%5B%22" + game + "%22%5D";
        Path list = fetcher.recent(address, "published/" + project + "-" + kind + "-" + game + ".json", "the builds of " + what);
        Build build;
        try {
            build = newest(new String(Files.readAllBytes(list), StandardCharsets.UTF_8));
        } catch (IOException | IllegalArgumentException | ClassCastException e) {
            throw new MissingData("The builds of " + what + " could not be read (" + e.getMessage() + ").", e);
        }
        if (build == null) throw new MissingData("There is no " + what + ".", null);
        return fetcher.get(build.address, build.sha1, "published/" + build.name, what);
    }

    /** The first in the list is the newest. Null when there is none, or none from where Modrinth keeps its files. */
    static Build newest(String json) {
        for (Object version : (List<?>) Json.parse(json)) {
            for (Object entry : (List<?>) ((Map<?, ?>) version).get("files")) {
                Map<?, ?> file = (Map<?, ?>) entry;
                String name = String.valueOf(file.get("filename"));
                String address = String.valueOf(file.get("url"));
                boolean fine = address.startsWith(FILES) && name.matches("[\\w.+ ()\\[\\]!'-]+\\.jar") && !name.startsWith(".");
                if (fine && Boolean.TRUE.equals(file.get("primary"))) return new Build(name, address, String.valueOf(((Map<?, ?>) file.get("hashes")).get("sha1")));
            }
        }
        return null;
    }
}
