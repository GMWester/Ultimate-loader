package io.github.gmwester.ultimateloader.fabric;

import io.github.gmwester.ultimateloader.util.Json;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Joins files that two mods both have at the same place, the way the game does when they come from two resource packs. */
final class Merge {
    private Merge() {}

    /** Returns null when the two cannot be joined, so that one of them has to do. */
    static byte[] join(String path, byte[] first, byte[] second) {
        if (path.startsWith("META-INF/services/")) return lines(first, second);
        String list = path.matches("data/[^/]+/tags/.+\\.json") ? "values" : path.matches("assets/[^/]+/atlases/.+\\.json") ? "sources"
                : path.matches("assets/[^/]+/font/.+\\.json") ? "providers" : null;
        boolean keys = path.matches("assets/[^/]+/(?:lang/.+|sounds)\\.json");
        if (list == null && !keys) return null;
        try {
            Map<String, Object> json = new LinkedHashMap<>(Json.parseObject(new String(first, StandardCharsets.UTF_8)));
            Map<String, Object> other = Json.parseObject(new String(second, StandardCharsets.UTF_8));
            if (keys) {
                for (Map.Entry<String, Object> entry : other.entrySet()) json.putIfAbsent(entry.getKey(), entry.getValue());
            } else {
                if (Boolean.TRUE.equals(other.get("replace")) || Boolean.TRUE.equals(json.get("replace"))) json.put("replace", true);
                Set<Object> all = new LinkedHashSet<>(items(json.get(list)));
                all.addAll(items(other.get(list)));
                json.put(list, new ArrayList<>(all));
            }
            return Json.write(json).getBytes(StandardCharsets.UTF_8);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static List<?> items(Object value) {
        return value instanceof List ? (List<?>) value : new ArrayList<>();
    }

    private static byte[] lines(byte[] first, byte[] second) {
        Set<String> all = new LinkedHashSet<>();
        for (byte[] text : new byte[][] {first, second}) {
            for (String line : new String(text, StandardCharsets.UTF_8).split("\\R")) all.add(line);
        }
        return String.join("\n", all).getBytes(StandardCharsets.UTF_8);
    }
}
