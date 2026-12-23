package io.github.gmwester.ultimateloader.link;

import io.github.gmwester.ultimateloader.game.GameIndex;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Between the names Forge and NeoForge have for their own classes. NeoForge began as a copy and has renamed nearly all of it since. */
public final class AcrossLoaders extends NameMap {
    private final Set<String> from;
    private final GameIndex to;
    private final Map<String, String> table = new LinkedHashMap<>();
    private final Map<String, List<String>> byShortName = new HashMap<>();
    private final Map<String, String> found = new HashMap<>();

    /**
     * @param from classes of the loader a mod was made for
     * @param to everything the host has
     */
    public AcrossLoaders(Set<String> from, GameIndex to) {
        this.from = from;
        this.to = to;
        for (String name : to.asSource().names()) {
            if (name.startsWith("net/minecraftforge/") || name.startsWith("net/neoforged/")) {
                byShortName.computeIfAbsent(name.substring(name.lastIndexOf('/') + 1), k -> new ArrayList<>()).add(name);
            }
        }
        try (BufferedReader in = new BufferedReader(new InputStreamReader(AcrossLoaders.class.getResourceAsStream("loaders.txt"), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                String[] p = line.trim().split("\\s+");
                if (p.length < 2 || p[0].startsWith("#")) continue;
                // Several lines may name the same class. The first that exists on the host is the one.
                for (int i = 0; i < 2; i++) table.merge(p[i], p[1 - i], (one, other) -> one + " " + other);
            }
        } catch (IOException e) {
            throw new IllegalStateException("The loader file is damaged: loaders.txt", e);
        }
    }

    @Override
    public synchronized String cls(String name) {
        boolean known = from.contains(name);
        if (!known && !name.startsWith("net/minecraftforge/") && !name.startsWith("net/neoforged/") || to.get(name) != null) return name;
        if (!found.containsKey(name)) found.put(name, search(name));
        String there = found.get(name);
        return there == null && !known ? name : there;
    }

    private String search(String name) {
        String there = known(name);
        if (there != null) return there;
        int nested = name.lastIndexOf('$');
        if (nested > 0) {
            String outer = cls(name.substring(0, nested));
            if (outer != null && to.get(outer + name.substring(nested)) != null) return outer + name.substring(nested);
        }
        List<String> same = byShortName.get(name.substring(name.lastIndexOf('/') + 1));
        return same != null && same.size() == 1 ? same.get(0) : null;
    }

    /** What the table says, for the class itself or else for the package it is in. */
    private String known(String name) {
        for (String part = name; part != null; part = part.contains("/") ? part.substring(0, part.lastIndexOf('/')) : null) {
            String options = table.get(part.equals(name) ? part : part + "/*");
            if (options == null) continue;
            for (String option : options.split(" ")) {
                String there = part.equals(name) ? option : option.substring(0, option.length() - 1) + name.substring(part.length() + 1);
                if (to.get(there) != null) return there;
            }
        }
        return null;
    }

    @Override
    public Target method(String owner, String name, String desc) {
        String there = cls(owner);
        return there == null ? null : new Target(there, name, desc(desc));
    }

    @Override
    public Target field(String owner, String name, String desc) {
        String there = cls(owner);
        return there == null ? null : new Target(there, name, desc(desc));
    }
}
