package io.github.gmwester.ultimateloader.net;

import io.github.gmwester.ultimateloader.names.NameTable;
import io.github.gmwester.ultimateloader.names.Namespace;
import io.github.gmwester.ultimateloader.names.ProguardReader;
import io.github.gmwester.ultimateloader.names.SrgReader;
import io.github.gmwester.ultimateloader.names.TinyReader;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** The game itself and the public name tables for it, straight from Mojang, Fabric and Forge. */
public final class GameFiles {
    private final Fetcher fetcher;
    private final String manifest;
    private final String fabric;
    private final String forge;

    public GameFiles(Fetcher fetcher) {
        this(fetcher, "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json", "https://maven.fabricmc.net/",
                "https://maven.minecraftforge.net/");
    }

    public GameFiles(Fetcher fetcher, String manifest, String fabric, String forge) {
        this.fetcher = fetcher;
        this.manifest = manifest;
        this.fabric = fabric;
        this.forge = forge;
    }

    /** The client, which has nearly everything the server has and more. */
    public Path client(McVersion version) throws MissingData {
        return mojang(version, "client", "client.jar", "Minecraft " + version);
    }

    public void read(McVersion version, Namespace namespace, NameTable into) throws MissingData {
        String what = "the name table for Minecraft " + version;
        switch (namespace) {
            case INTERMEDIARY:
                String fabricName = "intermediary-" + version + "-v2.jar";
                Path tiny = fetcher.get(fabric + "net/fabricmc/intermediary/" + version + "/" + fabricName, null, "names/" + fabricName, what);
                fromZip(tiny, "mappings/mappings.tiny", what, reader -> TinyReader.read(reader, into));
                break;
            case MOJANG:
                Path text = mojang(version, "client_mappings", "client.txt", what);
                try (Reader reader = Files.newBufferedReader(text, StandardCharsets.UTF_8)) {
                    ProguardReader.read(reader, into);
                } catch (IOException | RuntimeException e) {
                    throw damaged(text, what, e);
                }
                break;
            case SRG:
                boolean old = version.before("1.12.2");
                String forgeName = old ? "mcp-" + version + "-srg.zip" : "mcp_config-" + version + ".zip";
                Path srg = fetcher.get(forge + "de/oceanlabs/mcp/" + (old ? "mcp/" : "mcp_config/") + version + "/" + forgeName, null, "names/" + forgeName, what);
                fromZip(srg, old ? "joined.srg" : "config/joined.tsrg", what, reader -> SrgReader.read(reader, into));
                break;
            default:
        }
    }

    private interface Reading {
        void from(Reader reader) throws IOException;
    }

    private static void fromZip(Path file, String entry, String what, Reading reading) throws MissingData {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry found = zip.getEntry(entry);
            if (found == null) throw new IOException(entry + " is not in it");
            try (Reader reader = new InputStreamReader(zip.getInputStream(found), StandardCharsets.UTF_8)) {
                reading.from(reader);
            }
        } catch (IOException | RuntimeException e) {
            throw damaged(file, what, e);
        }
    }

    /** Throws the kept copy away, so that the next start fetches a new one. */
    private static MissingData damaged(Path file, String what, Exception cause) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            // Then it stays, and the message is the same next time.
        }
        return new MissingData("The download of " + what + " is damaged (" + cause.getMessage() + ").", cause);
    }

    private Path mojang(McVersion version, String key, String fileName, String what) throws MissingData {
        Object download = ((Map<?, ?>) info(version).get("downloads")).get(key);
        if (!(download instanceof Map)) throw new MissingData("Mojang does not offer " + what + ".", null);
        Object sha1 = ((Map<?, ?>) download).get("sha1");
        return fetcher.get(((Map<?, ?>) download).get("url").toString(), sha1 == null ? null : sha1.toString(),
                "game/" + version + "/" + fileName, what);
    }

    private Map<String, Object> info(McVersion version) throws MissingData {
        String what = "the list of Minecraft versions";
        Path list = fetcher.get(manifest, null, "game/versions.json", what);
        Map<?, ?> entry = find(list, version, what);
        if (entry == null) entry = find(fetcher.refresh(manifest, "game/versions.json", what), version, what); // newer than our copy
        if (entry == null) throw new MissingData("Mojang does not list a Minecraft version " + version + ".", null);
        Object sha1 = entry.get("sha1");
        what = "the description of Minecraft " + version;
        Path file = fetcher.get(entry.get("url").toString(), sha1 == null ? null : sha1.toString(), "game/" + version + "/version.json", what);
        return json(file, what);
    }

    private static Map<?, ?> find(Path list, McVersion version, String what) throws MissingData {
        Object versions = json(list, what).get("versions");
        for (Object entry : versions instanceof List ? (List<?>) versions : Collections.emptyList()) {
            if (version.equals(McVersion.parse(String.valueOf(((Map<?, ?>) entry).get("id"))))) return (Map<?, ?>) entry;
        }
        return null;
    }

    private static Map<String, Object> json(Path file, String what) throws MissingData {
        try {
            return Json.parseObject(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            throw damaged(file, what, e);
        }
    }
}
