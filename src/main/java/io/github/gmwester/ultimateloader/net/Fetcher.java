package io.github.gmwester.ultimateloader.net;

import io.github.gmwester.ultimateloader.util.Files2;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Downloads each file once and keeps it. Requests carry nothing but the address. */
public final class Fetcher {
    private static final int ATTEMPTS = 3;

    private final Path cache;

    public Fetcher(Path cache) {
        this.cache = cache;
    }

    /** The folder downloads are shared in, so that every instance on this computer can use them. */
    public static Path defaultCache() {
        String chosen = System.getProperty("ultimateloader.cache");
        if (chosen != null) return java.nio.file.Paths.get(chosen);
        String home = System.getProperty("user.home", ".");
        String system = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        if (system.contains("win")) {
            String local = System.getenv("LOCALAPPDATA");
            return java.nio.file.Paths.get(local == null ? home : local, "UltimateLoader", "cache");
        }
        if (system.contains("mac")) return java.nio.file.Paths.get(home, "Library", "Caches", "UltimateLoader");
        String xdg = System.getenv("XDG_CACHE_HOME");
        return xdg != null && !xdg.isEmpty() ? java.nio.file.Paths.get(xdg, "ultimate-loader")
                : java.nio.file.Paths.get(home, ".cache", "ultimate-loader");
    }

    /**
     * @param sha1 what the content must hash to, or null when the source does not say
     * @param name where to keep it inside the cache
     * @param what what it is, for the message when it cannot be had
     */
    public Path get(String address, String sha1, String name, String what) throws MissingData {
        Path file = cache.resolve(name);
        try {
            if (Files.isRegularFile(file) && Files.size(file) > 0 && (sha1 == null || sha1.equalsIgnoreCase(Files2.hash("SHA-1", file)))) {
                return file;
            }
        } catch (IOException e) {
            // Unreadable, so fetch it again.
        }
        return download(address, sha1, file, what);
    }

    /** Like {@link #get}, but asks the server again. Falls back to the kept copy when it cannot be reached. */
    public Path refresh(String address, String name, String what) throws MissingData {
        Path file = cache.resolve(name);
        try {
            return download(address, null, file, what);
        } catch (MissingData e) {
            if (Files.isRegularFile(file)) return file;
            throw e;
        }
    }

    /** Like {@link #refresh}, but content with a copy from the last day. */
    public Path recent(String address, String name, String what) throws MissingData {
        Path file = cache.resolve(name);
        try {
            long age = System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis();
            if (Files.size(file) > 0 && age >= 0 && age < 24 * 60 * 60 * 1000L) return file;
        } catch (IOException e) {
            // Not there yet.
        }
        return refresh(address, name, what);
    }

    private static Path download(String address, String sha1, Path file, String what) throws MissingData {
        String host = address;
        IOException last = null;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            Path part = null;
            try {
                URL url = new URL(address);
                host = url.getHost();
                Files.createDirectories(file.getParent());
                part = Files.createTempFile(file.getParent(), "download-", ".part");
                URLConnection connection = url.openConnection();
                connection.setConnectTimeout(15_000);
                connection.setReadTimeout(30_000);
                connection.setRequestProperty("User-Agent", "minecraft-mod-loader/1.0"); // some sites turn Java's own name away
                try (InputStream in = connection.getInputStream()) {
                    Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
                }
                if (sha1 != null && !sha1.equalsIgnoreCase(Files2.hash("SHA-1", part))) {
                    throw new IOException("the file that arrived is not the right one");
                }
                try {
                    Files.move(part, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
                }
                return file;
            } catch (IOException e) {
                last = e;
                if (e instanceof FileNotFoundException || refused(e)) break;
            } finally {
                try {
                    if (part != null) Files.deleteIfExists(part);
                } catch (IOException e) {
                    // A stray temporary file does no harm.
                }
            }
        }
        throw new MissingData("Could not download " + what + " from " + host + " (" + last.getMessage() + ").", last);
    }

    private static boolean refused(IOException e) {
        return e.getMessage() != null && e.getMessage().contains("response code: " + HttpURLConnection.HTTP_FORBIDDEN);
    }
}
