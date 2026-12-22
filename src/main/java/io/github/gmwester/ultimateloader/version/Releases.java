package io.github.gmwester.ultimateloader.version;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The Minecraft releases known when this loader was built, oldest first. */
public final class Releases {
    private static final List<McVersion> ALL = read();

    private Releases() {}

    public static List<McVersion> all() {
        return ALL;
    }

    private static List<McVersion> read() {
        List<McVersion> versions = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                Releases.class.getResourceAsStream("releases.txt"), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                if (!line.isEmpty() && line.charAt(0) != '#') {
                    versions.add(McVersion.parse(line));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("The loader file is damaged: releases.txt", e);
        }
        Collections.sort(versions);
        return Collections.unmodifiableList(versions);
    }
}
