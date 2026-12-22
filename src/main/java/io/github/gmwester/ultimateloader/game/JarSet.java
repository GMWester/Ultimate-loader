package io.github.gmwester.ultimateloader.game;

import io.github.gmwester.ultimateloader.util.Files2;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Classes spread over several jars. The first jar that has a class wins, as on a class path. */
public final class JarSet implements ClassSource, Closeable {
    private final Map<String, ZipFile> where = new LinkedHashMap<>();
    private final List<ZipFile> open = new ArrayList<>();

    public JarSet(Path... jars) {
        this(Arrays.asList(jars));
    }

    /** Files that are missing or are not jars are passed over. */
    public JarSet(Collection<Path> jars) {
        for (Path jar : jars) {
            if (!Files.isRegularFile(jar)) continue;
            ZipFile zip;
            try {
                zip = new ZipFile(jar.toFile());
            } catch (IOException | IllegalArgumentException e) {
                continue;
            }
            open.add(zip);
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.endsWith(".class") && !name.startsWith("META-INF/")) {
                    where.putIfAbsent(name.substring(0, name.length() - 6), zip);
                }
            }
        }
    }

    @Override
    public byte[] find(String name) {
        ZipFile zip = where.get(name);
        if (zip == null) return null;
        try (InputStream in = zip.getInputStream(zip.getEntry(name + ".class"))) {
            return Files2.readAll(in);
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public Set<String> names() {
        return Collections.unmodifiableSet(where.keySet());
    }

    @Override
    public void close() {
        for (ZipFile zip : open) {
            try {
                zip.close();
            } catch (IOException e) {
                // Nothing was written, so nothing is lost.
            }
        }
    }
}
