package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.game.Added;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.version.McVersion;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.util.Files2;
import io.github.gmwester.ultimateloader.util.Json;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Turns one mod file into another that the host's loader accepts and that fits its game. */
public final class ModTranslator {
    public static final class Result {
        /** Parts of the game to open for it, see {@link Rewritten#open}. */
        public final Set<String> open = new TreeSet<>();
        /** Ids of the mods inside it. */
        public final Set<String> inside = new TreeSet<>();
    }

    /** The mod cannot run here, whatever is done to it. The message says why, for the player. */
    public static class Unsuitable extends IOException {
        private static final long serialVersionUID = 1;

        Unsuitable(String message) {
            super(message);
        }
    }

    private final Host host;
    private final GameIndex game;
    private final Collection<String> present;
    private Added mixedIn = new Added();
    private McVersion madeFor;

    /**
     * @param game everything a mod can call on the host
     * @param present ids of mods the host has anyway, whose copies inside other mods are not needed
     */
    public ModTranslator(Host host, GameIndex game, Collection<String> present) {
        this.host = host;
        this.game = game;
        this.present = present;
    }

    /** @param more what the mod and those it needs add to the game's classes, in the mod's own names */
    public ModTranslator adding(Added more) {
        mixedIn = more;
        return this;
    }

    /** @param version the game the mod was made for */
    public ModTranslator from(McVersion version) {
        madeFor = version;
        return this;
    }

    /**
     * @param source the game the mod was made for, or null when it could not be had
     * @param rules hand-written replacements, or null
     */
    public Result translate(ModFile file, ModInfo mod, NameMap names, GameIndex source, Rules rules, Path out, Notes notes) throws IOException {
        Result result = new Result();
        Files.createDirectories(out.toAbsolutePath().getParent());
        Path part = Files.createTempFile(out.toAbsolutePath().getParent(), "translating-", ".part");
        try {
            write(file.path(), mod, names, source, rules, part, result, notes);
            Files.move(part, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
        return result;
    }

    private void write(Path in, ModInfo mod, NameMap names, GameIndex source, Rules replacements, Path out, Result result, Notes notes) throws IOException {
        Map<String, byte[]> classes = new LinkedHashMap<>();
        Map<String, byte[]> others = new LinkedHashMap<>();
        read(in, classes, others);

        List<String> configs = new ArrayList<>();
        for (ModInfo.MixinFile mixins : mod.mixins) configs.add(mixins.file);
        MixinRewriter.Result prepared = new MixinRewriter(mod.id, names, source, game, notes).rules(replacements)
                .without(host.loader.isForgeLike() && mod.loader.isFabricLike() ? MixinRewriter.notOnForge() : Collections.<String>emptySet()).otherGame(madeFor != null && !madeFor.equals(host.game)).rewrite(configs, classes, others);
        Rewritten rewritten = new ClassRewriter(mod.id, names, source, game, notes).adding(mixedIn).rename(prepared.renamed).rules(replacements).shims(prepared.shims).rewrite(prepared.classes);
        others = prepared.resources;
        Map<String, byte[]> lowered = new JavaLevel(JavaLevel.running(), new GameIndex()).lower(rewritten.classes,
                "ultimateloader/java/" + mod.id.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_]", "_") + "/");
        result.open.addAll(rewritten.open);
        if (mod.accessRules != null && others.containsKey(mod.accessRules)) {
            String rules = new String(others.get(mod.accessRules), StandardCharsets.UTF_8);
            result.open.addAll(mod.loader.isFabricLike() ? AccessRules.widener(rules, names) : AccessRules.transformer(rules, names));
        }

        List<String> nested = new ArrayList<>();
        for (String jar : mod.nestedJars) {
            byte[] content = others.remove(jar);
            byte[] translated = content == null ? null : nested(content, mod, names, source, replacements, result, notes);
            if (translated != null) {
                others.put(jar, translated);
                nested.add(jar);
            }
        }
        if (mod.loader.isFabricLike()) {
            Object root = Json.parse(new String(others.get(mod.source), StandardCharsets.UTF_8));
            Map<?, ?> json = root instanceof List ? (Map<?, ?>) ((List<?>) root).get(0) : (Map<?, ?>) root;
            others.put("fabric.mod.json", Json.write(fabricMetadata(json, nested, present)).getBytes(StandardCharsets.UTF_8));
            others.remove("quilt.mod.json");
        } else if (host.loader.isForgeLike()) {
            if (others.containsKey("META-INF/coremods.json")) notes.add(Notes.Kind.MIXIN, "coremods");
            ForgeMetadata.write(host, mod, others, nested);
        }

        try (OutputStream stream = Files.newOutputStream(out); ZipOutputStream zip = new ZipOutputStream(stream)) {
            zip.setLevel(1);
            for (Map.Entry<String, byte[]> entry : lowered.entrySet()) {
                put(zip, entry.getKey() + ".class", mod.loader.isForgeLike() ? io.github.gmwester.ultimateloader.fabric.OtherSide.remove(entry.getValue(), host.side) : entry.getValue());
            }
            for (Map.Entry<String, byte[]> entry : others.entrySet()) put(zip, entry.getKey(), entry.getValue());
        }
    }

    private static void put(ZipOutputStream zip, String name, byte[] content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content);
        zip.closeEntry();
    }

    /** Reads a jar, leaving out what a changed file cannot keep: signatures, and variants of classes for newer Java versions. */
    static void read(Path in, Map<String, byte[]> classes, Map<String, byte[]> others) throws IOException {
        try (ZipFile zip = new ZipFile(in.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || name.matches("META-INF/[^/]+\\.(?:SF|RSA|DSA|EC)")) continue;
                byte[] content;
                try (InputStream stream = zip.getInputStream(entry)) {
                    content = Files2.readAll(stream);
                }
                if (name.endsWith(".class") && !name.startsWith("META-INF/") && !name.endsWith("module-info.class")) {
                    classes.put(name.substring(0, name.length() - 6), content);
                } else if (name.equals("META-INF/MANIFEST.MF")) {
                    others.put(name, unsigned(content));
                } else {
                    others.put(name, content);
                }
            }
        }
    }

    private static byte[] unsigned(byte[] manifest) {
        try {
            Manifest m = new Manifest(new ByteArrayInputStream(manifest));
            m.getEntries().clear();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            m.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            return manifest;
        }
    }

    /** A jar inside the mod's jar. Returns null when it is not needed here. */
    private byte[] nested(byte[] content, ModInfo outer, NameMap names, GameIndex source, Rules rules, Result result, Notes notes) throws IOException {
        Path in = Files.createTempFile("nested-", ".jar");
        Path out = Files.createTempFile("nested-", ".jar");
        try {
            Files.write(in, content);
            ModFile file = ModReader.read(in);
            ModInfo mod = null;
            for (ModInfo identity : file.identities()) {
                if (mod == null || identity.loader == outer.loader) mod = identity;
            }
            if (mod == null) return isKnown(in) ? null : content;
            if (present.contains(mod.id)) return null;
            result.inside.add(mod.id);
            result.inside.addAll(mod.provides);
            write(in, mod, names, source, rules, out, result, notes);
            return Files.readAllBytes(out);
        } finally {
            Files.deleteIfExists(in);
            Files.deleteIfExists(out);
        }
    }

    /** Whether the host has a library already. Forge and NeoForge refuse to start with a second copy. */
    private boolean isKnown(Path library) {
        if (!host.loader.isForgeLike()) return false;
        try (io.github.gmwester.ultimateloader.game.JarSet jar = new io.github.gmwester.ultimateloader.game.JarSet(library)) {
            for (String name : jar.names()) {
                if (name.contains("/") && !name.endsWith("package-info") && game.get(name) != null && !GameIndex.isJavas(name)) return true;
            }
        }
        return false;
    }

    /** What the mod says about itself, without the parts that tie it to its old game. */
    private static Map<String, Object> fabricMetadata(Map<?, ?> old, List<String> nested, Collection<String> present) {
        Map<String, Object> json = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : old.entrySet()) json.put(entry.getKey().toString(), entry.getValue());
        json.put("schemaVersion", 1);
        for (String gone : new String[] {"breaks", "conflicts", "suggests", "recommends", "accessWidener"}) json.remove(gone);
        Map<String, Object> depends = new LinkedHashMap<>();
        if (json.get("depends") instanceof Map) {
            for (Object id : ((Map<?, ?>) json.get("depends")).keySet()) {
                if (id.toString().matches("minecraft|java|fabricloader|fabric-loader")) continue;
                // Fabric API is made of parts that come and go. Asking for one that has gone would stop the game.
                if (id.toString().startsWith("fabric") && !present.contains(id.toString())) continue;
                depends.put(id.toString(), "*");
            }
        }
        json.put("depends", depends);
        List<Object> jars = new ArrayList<>();
        for (String jar : nested) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("file", jar);
            jars.add(entry);
        }
        json.put("jars", jars);
        return json;
    }
}
