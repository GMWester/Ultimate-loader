package io.github.gmwester.ultimateloader.agent;

import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.mod.Loader;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Reads the player's mods folder and fills the private one the loader gets to see. */
final class ModsFolder {
    private final Host host;
    private final Path source;

    ModsFolder(Host host) {
        this.host = host;
        this.source = host.gameDir.resolve("mods");
    }

    /** Every file the host's own loader would look at, in a steady order. */
    List<Path> files() throws IOException {
        List<Path> files = new ArrayList<>();
        collect(source, files, true);
        Collections.sort(files);
        return files;
    }

    private void collect(Path folder, List<Path> files, boolean top) throws IOException {
        if (!Files.isDirectory(folder)) return;
        boolean oldForge = host.loader == Loader.FORGE && host.game.before("1.13");
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            for (Path entry : entries) {
                String name = entry.getFileName().toString().toLowerCase(Locale.ROOT);
                if (Files.isDirectory(entry)) {
                    boolean versionFolder = top && oldForge && name.equals(host.game.toString());
                    if (versionFolder || host.loader == Loader.QUILT && !name.startsWith(".")) collect(entry, files, false);
                } else if (name.endsWith(".jar") || oldForge && (name.endsWith(".zip") || name.endsWith(".litemod"))) {
                    files.add(entry);
                }
            }
        }
    }

    /** Where a file from the player's folder belongs in the private one. */
    Path placeFor(Path file, Path privateFolder) {
        return privateFolder.resolve(source.relativize(file).toString());
    }

    /** An empty folder for this start. A leftover that cannot be cleared, such as one still in use, is avoided. */
    static Path empty(Path root) throws IOException {
        Files.createDirectories(root);
        Path folder = root.resolve("mods");
        try {
            clear(folder);
        } catch (IOException e) {
            folder = Files.createTempDirectory(root, "start-").resolve("mods");
        }
        Files.createDirectories(folder);
        return folder;
    }

    private static void clear(Path folder) throws IOException {
        if (!Files.exists(folder)) return;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            for (Path entry : entries) {
                if (Files.isDirectory(entry, java.nio.file.LinkOption.NOFOLLOW_LINKS)) clear(entry);
                Files.deleteIfExists(entry);
            }
        }
    }

    /** Puts a file in place without using disk space twice where the disk allows it. */
    static void place(Path file, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        try {
            Files.createLink(target, file.toRealPath());
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
