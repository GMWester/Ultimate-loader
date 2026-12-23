package io.github.gmwester.ultimateloader.net;

import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.util.Files2;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * The edition of Fabric API that the Sinytra project makes for Forge and NeoForge. It exists for a few
 * versions of the game, and there it does more than a translation of the original could.
 */
public final class ForgeFabricApi {
    private final Fetcher fetcher;
    private final String list;

    public ForgeFabricApi(Fetcher fetcher) {
        this(fetcher, "https://api.modrinth.com/v2/project/forgified-fabric-api/version");
    }

    ForgeFabricApi(Fetcher fetcher, String list) {
        this.fetcher = fetcher;
        this.list = list;
    }

    /** Returns null when there is none for this host. */
    public Path forHost(McVersion game, Loader loader) throws MissingData {
        String what = "the Forge edition of Fabric API";
        Path versions = fetcher.recent(list, "fabric-api/forge-versions.json", "the list of versions of " + what);
        Map<?, ?> best = null;
        try {
            for (Object entry : (List<?>) Json.parse(new String(Files.readAllBytes(versions), StandardCharsets.UTF_8))) {
                Map<?, ?> version = (Map<?, ?>) entry;
                if (!((List<?>) version.get("loaders")).contains(loader.name().toLowerCase(java.util.Locale.ROOT))) continue;
                boolean fits = false;
                for (Object name : (List<?>) version.get("game_versions")) fits |= game.equals(McVersion.parse(name.toString()));
                if (!fits) continue;
                // The newest comes first.
                if (best == null || !"release".equals(best.get("version_type")) && "release".equals(version.get("version_type"))) best = version;
            }
            if (best == null) return null;
            Map<?, ?> file = null;
            for (Object entry : (List<?>) best.get("files")) {
                if (file == null || Boolean.TRUE.equals(((Map<?, ?>) entry).get("primary"))) file = (Map<?, ?>) entry;
            }
            String name = file.get("filename").toString().replaceAll("[^A-Za-z0-9+._-]", "_");
            String sha1 = ((Map<?, ?>) file.get("hashes")).get("sha1").toString();
            Path original = fetcher.get(file.get("url").toString(), sha1, "fabric-api/" + name, what);
            Path ours = original.resolveSibling(name.replaceAll("\\.jar$", "") + "-shared.jar");
            if (!Files.isRegularFile(ours) || Files.getLastModifiedTime(ours).compareTo(Files.getLastModifiedTime(original)) < 0) withoutLoader(original, ours);
            return ours;
        } catch (IOException | RuntimeException e) {
            if (e instanceof MissingData) throw (MissingData) e;
            throw new MissingData("The list of versions of " + what + " could not be read (" + e.getMessage() + ").", e);
        }
    }

    /** Its copy of Fabric's loader does not know our mods, and there can only be one. */
    private static void withoutLoader(Path in, Path out) throws IOException {
        Path part = Files.createTempFile(out.getParent(), "copy-", ".part");
        try (ZipFile zip = new ZipFile(in.toFile())) {
            Set<String> gone = new HashSet<>();
            ZipEntry listed = zip.getEntry("META-INF/jarjar/metadata.json");
            byte[] left = null;
            if (listed != null) {
                Map<String, Object> json = Json.parseObject(new String(read(zip, listed), StandardCharsets.UTF_8));
                List<Object> jars = new ArrayList<>();
                for (Object jar : (List<?>) json.get("jars")) {
                    Object artifact = ((Map<?, ?>) ((Map<?, ?>) jar).get("identifier")).get("artifact");
                    if (artifact.equals("forgified-fabric-loader") || artifact.equals("fabric-loader")) gone.add(((Map<?, ?>) jar).get("path").toString());
                    else jars.add(jar);
                }
                json.put("jars", jars);
                left = Json.write(json).getBytes(StandardCharsets.UTF_8);
            }
            try (OutputStream file = Files.newOutputStream(part); ZipOutputStream copy = new ZipOutputStream(file)) {
                copy.setLevel(1);
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (gone.contains(entry.getName()) || entry.getName().matches("META-INF/[^/]+\\.(?:SF|RSA|DSA|EC)")) continue;
                    copy.putNextEntry(new ZipEntry(entry.getName()));
                    copy.write(listed != null && entry.getName().equals(listed.getName()) ? left : read(zip, entry));
                    copy.closeEntry();
                }
            }
            Files.move(part, out, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private static byte[] read(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return Files2.readAll(in);
        }
    }
}
