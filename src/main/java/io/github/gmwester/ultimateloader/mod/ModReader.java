package io.github.gmwester.ultimateloader.mod;

import io.github.gmwester.ultimateloader.mod.ModInfo.Dependency;
import io.github.gmwester.ultimateloader.mod.ModInfo.Entrypoint;
import io.github.gmwester.ultimateloader.mod.ModInfo.MixinFile;
import io.github.gmwester.ultimateloader.util.Files2;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.util.Toml;
import io.github.gmwester.ultimateloader.version.VersionRange;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

/** Works out what a file in the mods folder is. It never throws: a bad file is an answer too. */
public final class ModReader {
    private static final String[] OLD_FORGE_MOD = {"Lnet/minecraftforge/fml/common/Mod;", "Lcpw/mods/fml/common/Mod;"};

    private final ZipFile zip;
    private final Path path;
    private final Map<String, String> manifest = new LinkedHashMap<>();
    private final List<ModInfo> found = new ArrayList<>();
    private String broken;

    private ModReader(ZipFile zip, Path path) {
        this.zip = zip;
        this.path = path;
    }

    public static ModFile read(Path path) {
        String sha256 = "";
        try {
            sha256 = Files2.hash("SHA-256", path);
            try (ZipFile zip = open(path)) {
                ModReader reader = new ModReader(zip, path);
                reader.identify();
                String problem = reader.found.isEmpty() ? reader.broken : null;
                return new ModFile(path, sha256, reader.found, reader.manifest, problem);
            }
        } catch (IOException | RuntimeException | LinkageError e) {
            return new ModFile(path, sha256, Collections.<ModInfo>emptyList(), Collections.<String, String>emptyMap(), why(path, e));
        }
    }

    private static ZipFile open(Path path) throws IOException {
        try {
            return new ZipFile(path.toFile());
        } catch (IllegalArgumentException e) {
            // Java 8 refuses names that are not UTF-8. Old mods have them.
            return new ZipFile(path.toFile(), StandardCharsets.ISO_8859_1);
        }
    }

    private static String why(Path path, Throwable error) {
        byte[] start = new byte[64];
        int length = 0;
        try (InputStream in = Files.newInputStream(path)) {
            length = Math.max(0, in.read(start));
        } catch (IOException e) {
            return "This file could not be read: " + e.getMessage();
        }
        if (length == 0) {
            return "This file is empty. The download probably failed.";
        }
        String text = new String(start, 0, length, StandardCharsets.ISO_8859_1).trim().toLowerCase(java.util.Locale.ROOT);
        if (text.startsWith("<")) {
            return "This is not a mod file. It looks like a web page saved under the wrong name.";
        }
        if (text.startsWith("pk")) {
            return "This file is damaged or was not downloaded completely.";
        }
        return "This is not a mod file (" + error.getMessage() + ").";
    }

    private void identify() throws IOException {
        readManifest();
        attempt("fabric.mod.json", this::fabric);
        attempt("quilt.mod.json", this::quilt);
        attempt("META-INF/neoforge.mods.toml", text -> forge(text, true));
        attempt("META-INF/mods.toml", text -> forge(text, false));
        boolean modernForge = zip.getEntry("META-INF/mods.toml") != null || zip.getEntry("META-INF/neoforge.mods.toml") != null;
        if (!modernForge && (found.isEmpty() || zip.getEntry("mcmod.info") != null)) {
            oldForge();
        }
        if (modernForge && found.size() > 1 && found.get(0).loader.isFabricLike() && !hasForgeCode()) found.removeIf(mod -> mod.loader.isForgeLike());
        attempt("litemod.json", this::liteLoader);
        attempt("riftmod.json", this::rift);
        if (found.isEmpty() && broken == null) {
            modLoader();
        }
    }

    /** Whether any class carries the mark that Forge and NeoForge start a mod by. A file without classes needs none. */
    private boolean hasForgeCode() throws IOException {
        boolean any = false;
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (!entry.getName().endsWith(".class")) continue;
            any = true;
            try (InputStream in = zip.getInputStream(entry)) {
                String content = new String(Files2.readAll(in), StandardCharsets.ISO_8859_1);
                if (content.contains("Lnet/minecraftforge/fml/common/Mod;") || content.contains("Lnet/neoforged/fml/common/Mod;")) return true;
            }
        }
        return !any;
    }

    private interface Part {
        ModInfo read(String text);
    }

    private void attempt(String entry, Part part) throws IOException {
        String text = text(entry);
        if (text == null) return;
        try {
            ModInfo mod = part.read(text);
            mod.source = entry;
            found.add(mod);
        } catch (IllegalArgumentException | ClassCastException e) {
            broken = "Its description file " + entry + " is broken (" + e.getMessage() + ").";
        }
    }

    private String text(String entry) throws IOException {
        ZipEntry e = zip.getEntry(entry);
        if (e == null) return null;
        try (InputStream in = zip.getInputStream(e)) {
            return new String(Files2.readAll(in), StandardCharsets.UTF_8);
        }
    }

    private void readManifest() throws IOException {
        ZipEntry e = zip.getEntry("META-INF/MANIFEST.MF");
        if (e == null) return;
        try (InputStream in = zip.getInputStream(e)) {
            for (Map.Entry<Object, Object> line : new Manifest(in).getMainAttributes().entrySet()) {
                manifest.put(line.getKey().toString(), line.getValue().toString());
            }
        } catch (IOException | IllegalArgumentException x) {
            // Loaders ignore a broken manifest, and nothing essential is in it.
        }
    }

    private ModInfo fabric(String text) {
        Object root = Json.parse(text);
        Map<?, ?> json = root instanceof List ? (Map<?, ?>) ((List<?>) root).get(0) : (Map<?, ?>) root;
        ModInfo mod = new ModInfo(Loader.FABRIC);
        mod.id = string(json.get("id"), "");
        if (mod.id.isEmpty()) throw new IllegalArgumentException("it has no id");
        mod.version = string(json.get("version"), "");
        mod.name = string(json.get("name"), "");
        mod.description = string(json.get("description"), "");
        mod.side = side(string(json.get("environment"), "*"));
        entrypoints(mod, json.get("entrypoints"));
        mixins(mod, json.get("mixins"));
        mod.accessRules = string(json.get("accessWidener"), null);
        for (Object jar : list(json.get("jars"))) {
            mod.nestedJars.add(string(jar instanceof Map ? ((Map<?, ?>) jar).get("file") : jar, ""));
        }
        for (Object id : list(json.get("provides"))) mod.provides.add(id.toString());
        for (Map.Entry<?, ?> depend : map(json.get("depends")).entrySet()) {
            String id = depend.getKey().toString();
            if (id.equals("minecraft")) mod.game = VersionRange.fabric(depend.getValue());
            mod.depends.add(new Dependency(id, String.valueOf(depend.getValue()), true));
        }
        return mod;
    }

    private ModInfo quilt(String text) {
        Map<String, Object> json = Json.parseObject(text);
        Map<?, ?> main = map(json.get("quilt_loader"));
        ModInfo mod = new ModInfo(Loader.QUILT);
        mod.id = string(main.get("id"), "");
        if (mod.id.isEmpty()) throw new IllegalArgumentException("it has no id");
        mod.version = string(main.get("version"), "");
        mod.name = string(map(main.get("metadata")).get("name"), "");
        mod.description = string(map(main.get("metadata")).get("description"), "");
        mod.side = side(string(map(json.get("minecraft")).get("environment"), "*"));
        entrypoints(mod, main.get("entrypoints"));
        mixins(mod, json.get("mixin"));
        List<?> access = list(json.get("access_widener"));
        mod.accessRules = access.isEmpty() ? null : access.get(0).toString();
        for (Object jar : list(main.get("jars"))) mod.nestedJars.add(jar.toString());
        for (Object provided : list(main.get("provides"))) {
            mod.provides.add(string(provided instanceof Map ? ((Map<?, ?>) provided).get("id") : provided, ""));
        }
        for (Object depend : list(main.get("depends"))) {
            if (depend instanceof Map) {
                Map<?, ?> d = (Map<?, ?>) depend;
                String id = withoutGroup(string(d.get("id"), ""));
                if (id.equals("minecraft")) mod.game = quiltRange(d.get("versions"));
                mod.depends.add(new Dependency(id, String.valueOf(d.get("versions")), !Boolean.TRUE.equals(d.get("optional"))));
            } else {
                mod.depends.add(new Dependency(withoutGroup(depend.toString()), "*", true));
            }
        }
        return mod;
    }

    private static VersionRange quiltRange(Object versions) {
        if (versions instanceof Map) {
            Map<?, ?> choice = (Map<?, ?>) versions;
            if (choice.get("any") != null) return VersionRange.quilt(choice.get("any"));
            StringBuilder all = new StringBuilder();
            for (Object part : list(choice.get("all"))) all.append(part).append(' ');
            return VersionRange.quilt(all.toString());
        }
        return versions == null ? VersionRange.quilt("*") : VersionRange.quilt(versions);
    }

    private static String withoutGroup(String id) {
        return id.substring(id.indexOf(':') + 1);
    }

    private static void entrypoints(ModInfo mod, Object json) {
        for (Map.Entry<?, ?> group : map(json).entrySet()) {
            List<Entrypoint> entries = new ArrayList<>();
            for (Object entry : list(group.getValue())) {
                if (entry instanceof Map) {
                    Map<?, ?> e = (Map<?, ?>) entry;
                    entries.add(new Entrypoint(string(e.get("adapter"), "default"), string(e.get("value"), "")));
                } else {
                    entries.add(new Entrypoint("default", entry.toString()));
                }
            }
            mod.entrypoints.put(group.getKey().toString(), entries);
        }
    }

    private static void mixins(ModInfo mod, Object json) {
        for (Object mixin : list(json)) {
            if (mixin instanceof Map) {
                Map<?, ?> m = (Map<?, ?>) mixin;
                mod.mixins.add(new MixinFile(string(m.get("config"), ""), side(string(m.get("environment"), "*"))));
            } else {
                mod.mixins.add(new MixinFile(mixin.toString(), "*"));
            }
        }
    }

    private static String side(String environment) {
        if (environment.equals("client")) return "client";
        if (environment.equals("server") || environment.equals("dedicated_server")) return "server";
        return "*";
    }

    private ModInfo forge(String text, boolean neoforgeFile) {
        Map<String, Object> toml = Toml.parse(text);
        List<?> mods = list(toml.get("mods"));
        if (mods.isEmpty()) throw new IllegalArgumentException("it lists no mods");
        Map<?, ?> first = (Map<?, ?>) mods.get(0);
        String id = string(first.get("modId"), "");
        if (id.isEmpty()) throw new IllegalArgumentException("it has no modId");
        List<Dependency> depends = new ArrayList<>();
        VersionRange game = VersionRange.UNKNOWN;
        boolean neoforge = neoforgeFile;
        boolean forge = false;
        Object all = toml.get("dependencies");
        List<Object> entries = new ArrayList<>(list(all instanceof Map ? ((Map<?, ?>) all).get(id) : all));
        if (all instanceof Map) {
            Set<String> ids = new HashSet<>();
            for (Object other : mods) ids.add(string(((Map<?, ?>) other).get("modId"), ""));
            // Some authors rename a mod and forget to do it here. The file still needs what is listed.
            for (Map.Entry<?, ?> group : ((Map<?, ?>) all).entrySet()) {
                if (!ids.contains(group.getKey().toString())) entries.addAll(list(group.getValue()));
            }
        }
        for (Object entry : entries) {
            Map<?, ?> d = (Map<?, ?>) entry;
            String on = string(d.get("modId"), "");
            String range = string(d.get("versionRange"), "");
            if (on.equals("minecraft")) game = VersionRange.maven(range);
            neoforge |= on.equals("neoforge");
            forge |= on.equals("forge");
            boolean required = d.get("type") == null ? !Boolean.FALSE.equals(d.get("mandatory"))
                    : d.get("type").toString().equalsIgnoreCase("required");
            depends.add(new Dependency(on, range, required));
        }
        ModInfo mod = new ModInfo(neoforge && !(forge && !neoforgeFile) ? Loader.NEOFORGE : Loader.FORGE);
        mod.id = id;
        mod.game = game;
        mod.depends.addAll(depends);
        mod.version = string(first.get("version"), "");
        if (mod.version.contains("${") || mod.version.isEmpty()) {
            mod.version = manifest.containsKey("Implementation-Version") ? manifest.get("Implementation-Version") : "";
        }
        mod.name = string(first.get("displayName"), "");
        mod.description = string(first.get("description"), "").trim();
        for (Object other : mods.subList(1, mods.size())) {
            mod.provides.add(string(((Map<?, ?>) other).get("modId"), ""));
        }
        for (Object mixin : list(toml.get("mixins"))) {
            mod.mixins.add(new MixinFile(string(((Map<?, ?>) mixin).get("config"), ""), "*"));
        }
        manifestMixins(mod);
        if (zip.getEntry("META-INF/accesstransformer.cfg") != null) mod.accessRules = "META-INF/accesstransformer.cfg";
        mod.nestedJars.addAll(nested(zip));
        return mod;
    }

    /** The files inside a file of Forge or NeoForge. */
    private static List<String> nested(ZipFile zip) {
        List<String> all = new ArrayList<>();
        ZipEntry entry = zip.getEntry("META-INF/jarjar/metadata.json");
        if (entry == null) return all;
        try (InputStream in = zip.getInputStream(entry)) {
            for (Object jar : list(Json.parseObject(new String(Files2.readAll(in), StandardCharsets.UTF_8)).get("jars"))) all.add(string(((Map<?, ?>) jar).get("path"), ""));
        } catch (IOException | IllegalArgumentException | ClassCastException e) {
            // The mod still loads without its extra libraries, and the loader says which are missing.
        }
        return all;
    }

    /** The same for a file that need not be a mod. */
    public static List<String> nested(Path file) {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            return nested(zip);
        } catch (IOException e) {
            return new ArrayList<>();
        }
    }

    private void manifestMixins(ModInfo mod) {
        String configs = manifest.get("MixinConfigs");
        if (configs == null) return;
        for (String config : configs.split(",")) {
            // Forge has two places for them, and some mods use both.
            boolean known = mod.mixins.stream().anyMatch(mixin -> mixin.file.equals(config.trim()));
            if (!config.trim().isEmpty() && !known) mod.mixins.add(new MixinFile(config.trim(), "*"));
        }
    }

    private void oldForge() throws IOException {
        Map<?, ?> info = Collections.emptyMap();
        String text = text("mcmod.info");
        if (text != null) {
            try {
                Object json = Json.parse(text);
                List<?> mods = json instanceof Map ? list(((Map<?, ?>) json).get("modList")) : list(json);
                if (!mods.isEmpty()) info = (Map<?, ?>) mods.get(0);
            } catch (IllegalArgumentException | ClassCastException e) {
                // Forge ignores a broken mcmod.info too. The main class is what counts.
            }
        }
        Map<String, String> main = oldForgeMainClass();
        if (main == null && info.isEmpty() && !manifest.containsKey("FMLCorePlugin")) {
            return;
        }
        if (main == null) main = Collections.emptyMap();
        ModInfo mod = new ModInfo(Loader.FORGE);
        String fileName = path.getFileName().toString();
        mod.id = main.containsKey("modid") ? main.get("modid") : string(info.get("modid"), fileName.replaceAll("\\.[^.]*$", ""));
        mod.name = string(info.get("name"), main.containsKey("name") ? main.get("name") : "");
        mod.version = main.containsKey("version") ? main.get("version") : string(info.get("version"), "");
        mod.description = string(info.get("description"), "");
        mod.game = VersionRange.maven(main.get("acceptedMinecraftVersions"));
        if (mod.game.isUnknown()) mod.game = VersionRange.fabric(string(info.get("mcversion"), ""));
        if (mod.game.isUnknown()) {
            boolean oldest = OLD_FORGE_MOD[1].equals(main.get("annotation"));
            boolean newer = OLD_FORGE_MOD[0].equals(main.get("annotation"));
            mod.game = VersionRange.maven(oldest ? "(,1.7.10]" : newer ? "[1.8,1.12.2]" : "(,1.12.2]");
        }
        mod.source = "mcmod.info";
        manifestMixins(mod);
        String rules = manifest.get("FMLAT");
        if (rules != null) mod.accessRules = "META-INF/" + rules.trim().split("\\s+")[0];
        mod.nestedJars.addAll(nested(zip)); // newer files may have an old description as well
        found.add(mod);
    }

    /** What the class marked with Forge's old @Mod says, or null when there is none. */
    private Map<String, String> oldForgeMainClass() throws IOException {
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (!entry.getName().endsWith(".class") || entry.getName().startsWith("META-INF/")) continue;
            byte[] content;
            try (InputStream in = zip.getInputStream(entry)) {
                content = Files2.readAll(in);
            }
            final Map<String, String> values = new LinkedHashMap<>();
            try {
                new ClassReader(content).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public AnnotationVisitor visitAnnotation(String type, boolean visible) {
                        if (!type.equals(OLD_FORGE_MOD[0]) && !type.equals(OLD_FORGE_MOD[1])) return null;
                        values.put("annotation", type);
                        return new AnnotationVisitor(Opcodes.ASM9) {
                            @Override
                            public void visit(String name, Object value) {
                                values.put(name, String.valueOf(value));
                            }
                        };
                    }
                }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            } catch (RuntimeException e) {
                continue; // not a class file, whatever its name says
            }
            if (!values.isEmpty()) return values;
        }
        return null;
    }

    private ModInfo liteLoader(String text) {
        Map<String, Object> json = Json.parseObject(text);
        ModInfo mod = new ModInfo(Loader.LITELOADER);
        mod.id = string(json.get("name"), "");
        mod.name = string(json.get("displayName"), "");
        mod.version = string(json.get("version"), "");
        mod.description = string(json.get("description"), "");
        mod.game = VersionRange.fabric(string(json.get("mcversion"), ""));
        mixins(mod, json.get("mixinConfigs"));
        mod.side = "client";
        return mod;
    }

    private ModInfo rift(String text) {
        Map<String, Object> json = Json.parseObject(text);
        ModInfo mod = new ModInfo(Loader.RIFT);
        mod.id = string(json.get("id"), "");
        mod.name = string(json.get("name"), "");
        mod.game = VersionRange.maven("[1.13,1.13.2]");
        for (Object listener : list(json.get("listeners"))) {
            mod.entrypoints.computeIfAbsent("listener", k -> new ArrayList<>()).add(new Entrypoint("default",
                    string(listener instanceof Map ? ((Map<?, ?>) listener).get("class") : listener, "")));
        }
        return mod;
    }

    private void modLoader() {
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            String name = entries.nextElement().getName();
            String simple = name.substring(name.lastIndexOf('/') + 1);
            if (simple.startsWith("mod_") && simple.endsWith(".class") && !simple.contains("$")) {
                ModInfo mod = new ModInfo(Loader.MODLOADER);
                mod.id = simple.substring(0, simple.length() - 6);
                mod.name = mod.id.substring(4);
                mod.game = VersionRange.maven("(,1.5.2]");
                mod.source = name;
                found.add(mod);
                return;
            }
        }
    }

    private static String string(Object value, String otherwise) {
        return value == null ? otherwise : value.toString();
    }

    private static Map<?, ?> map(Object value) {
        return value instanceof Map ? (Map<?, ?>) value : Collections.emptyMap();
    }

    private static List<?> list(Object value) {
        if (value instanceof List) return (List<?>) value;
        if (value instanceof Collection) return new ArrayList<>((Collection<?>) value);
        return value == null ? Collections.emptyList() : Collections.singletonList(value);
    }
}
