package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.util.Toml;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

/** Describes a translated Forge or NeoForge mod in the words of the host's loader, without what ties it to its old game. */
final class ForgeMetadata {
    private static final String JARS = "META-INF/jarjar/metadata.json";

    private ForgeMetadata() {}

    /** @param nested paths of the jars inside that are still there */
    static void write(Host host, ModInfo mod, Map<String, byte[]> files, List<String> nested) {
        byte[] says = files.get("META-INF/MANIFEST.MF");
        if (says != null && new String(says, StandardCharsets.UTF_8).matches("(?s).*FMLModType: *(?:GAME)?LIBRARY\\b.*") && !mod.source.endsWith(".toml")) {
            jars(files, nested); // no mod itself, only a box for others
            return;
        }
        boolean named = host.loader == Loader.NEOFORGE && host.game.atLeast("1.20.5");
        byte[] old = files.get(mod.source);
        Map<String, Object> toml = old != null && mod.source.endsWith(".toml") ? Toml.parse(new String(old, StandardCharsets.UTF_8)) : fromInfo(mod);
        for (String gone : new String[] {"META-INF/mods.toml", "META-INF/neoforge.mods.toml", "META-INF/coremods.json", "META-INF/accesstransformer.cfg"}) files.remove(gone);

        StringBuilder text = new StringBuilder();
        put(text, "modLoader", toml.get("modLoader") == null ? "javafml" : toml.get("modLoader"));
        put(text, "loaderVersion", "[1,)");
        put(text, "license", toml.get("license") == null ? "Unknown" : toml.get("license"));
        for (String key : new String[] {"issueTrackerURL", "showAsResourcePack", "showAsDataPack"}) put(text, key, toml.get(key));
        for (Object entry : list(toml.get("mods"))) {
            text.append("\n[[mods]]\n");
            for (Map.Entry<?, ?> value : ((Map<?, ?>) entry).entrySet()) {
                String key = value.getKey().toString();
                put(text, key, key.equals("version") && value.getValue().toString().contains("${") ? mod.version.isEmpty() ? "0" : mod.version : value.getValue());
            }
        }
        Object all = toml.get("dependencies");
        for (Map.Entry<?, ?> of : (all instanceof Map ? (Map<?, ?>) all : Collections.emptyMap()).entrySet()) {
            for (Object entry : list(of.getValue())) {
                Map<?, ?> depend = (Map<?, ?>) entry;
                String id = String.valueOf(depend.get("modId"));
                if (id.matches("forge|neoforge|minecraft|null")) continue;
                // Whether everything it needs is there has been checked already. This is only about who starts first.
                text.append("\n[[dependencies.").append(quote(of.getKey())).append("]]\n");
                put(text, "modId", id);
                if (named) put(text, "type", "optional");
                else put(text, "mandatory", false);
                put(text, "versionRange", "[0,)");
                // What a mod needs comes first. For the rest its own words count, or two mods could wait for each other.
                boolean unsaid = depend.get("ordering") == null || depend.get("ordering").equals("NONE");
                boolean needed = Boolean.TRUE.equals(depend.get("mandatory")) || "required".equals(depend.get("type"));
                put(text, "ordering", !unsaid ? depend.get("ordering") : needed ? "AFTER" : "NONE");
                put(text, "side", depend.get("side") == null ? "BOTH" : depend.get("side"));
            }
        }
        List<String> configs = new ArrayList<>();
        for (ModInfo.MixinFile mixins : mod.mixins) {
            if (files.containsKey(mixins.file)) configs.add(mixins.file);
        }
        if (named) {
            for (String config : configs) {
                text.append("\n[[mixins]]\n");
                put(text, "config", config);
            }
        }
        files.put(named ? "META-INF/neoforge.mods.toml" : "META-INF/mods.toml", text.toString().getBytes(StandardCharsets.UTF_8));
        files.put("META-INF/MANIFEST.MF", manifest(files.get("META-INF/MANIFEST.MF"), named ? Collections.<String>emptyList() : configs));
        jars(files, nested);
    }

    private static Map<String, Object> fromInfo(ModInfo mod) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("modId", mod.id);
        entry.put("version", mod.version.isEmpty() ? "0" : mod.version);
        entry.put("displayName", mod.title());
        entry.put("description", mod.description);
        Map<String, Object> toml = new LinkedHashMap<>();
        toml.put("mods", Collections.singletonList(entry));
        return toml;
    }

    private static List<?> list(Object value) {
        return value instanceof List ? (List<?>) value : value == null ? Collections.emptyList() : Collections.singletonList(value);
    }

    /** Only plain values. Nothing nested in there is of use to another version. */
    private static void put(StringBuilder text, String key, Object value) {
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            text.append(key.matches("[A-Za-z0-9_-]+") ? key : quote(key)).append("=").append(quote(value)).append('\n');
        }
    }

    private static String quote(Object value) {
        return Json.write(value).trim();
    }

    private static byte[] manifest(byte[] old, Collection<String> configs) {
        Manifest manifest = new Manifest();
        try {
            if (old != null) manifest = new Manifest(new ByteArrayInputStream(old));
        } catch (IOException e) {
            // A new one, then.
        }
        Attributes main = manifest.getMainAttributes();
        for (String gone : new String[] {"MixinConfigs", "MixinConnector", "TweakClass", "TweakOrder", "FMLCorePlugin", "FMLCorePluginContainsFMLMod", "FMLAT", "ForceLoadAsMod"}) {
            main.remove(new Attributes.Name(gone));
        }
        main.putIfAbsent(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (!configs.isEmpty()) main.put(new Attributes.Name("MixinConfigs"), String.join(",", configs));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            manifest.write(out);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    private static void jars(Map<String, byte[]> files, List<String> nested) {
        byte[] old = files.remove(JARS);
        if (old == null || nested.isEmpty()) return;
        List<Object> kept = new ArrayList<>();
        for (Object entry : list(Json.parseObject(new String(old, StandardCharsets.UTF_8)).get("jars"))) {
            Map<String, Object> jar = new LinkedHashMap<>();
            for (Map.Entry<?, ?> value : ((Map<?, ?>) entry).entrySet()) jar.put(value.getKey().toString(), value.getValue());
            if (!nested.contains(String.valueOf(jar.get("path")))) continue;
            jar.remove("isObfuscated");
            kept.add(jar);
        }
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("jars", kept);
        files.put(JARS, Json.write(json).getBytes(StandardCharsets.UTF_8));
    }
}
