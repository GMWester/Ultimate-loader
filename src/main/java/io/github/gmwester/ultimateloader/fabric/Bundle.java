package io.github.gmwester.ultimateloader.fabric;

import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.util.Files2;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/**
 * Packs Fabric mods, already translated, into one mod file for Forge or NeoForge. They share one file
 * because these loaders refuse two files with classes in the same package, and Fabric mods often
 * carry copies of the same libraries. Inside it is what Fabric itself would have provided as well.
 */
public final class Bundle {
    /** Where the code that runs inside the game is kept in this loader's file. */
    private static final String STORED = "/io/github/gmwester/ultimateloader/bridge-files/";
    private static final String IN_GAME = "io/github/gmwester/ultimateloader/bridge/";
    private static final String HELPERS = "io/github/gmwester/ultimateloader/util/";
    private static final String DATA = "ultimateloader/fabric/";

    private static final class Part {
        Map<String, Object> json;
        McVersion version;
        final Map<String, byte[]> classes = new LinkedHashMap<>();
        final Map<String, byte[]> others = new LinkedHashMap<>();

        String id() {
            return String.valueOf(json.get("id"));
        }
    }

    private final Host host;
    private final Set<String> taken = new HashSet<>();
    private final Map<String, Part> parts = new LinkedHashMap<>();
    private final Set<String> listed = new LinkedHashSet<>();

    /** @param hostClasses names of classes the host has anyway, in its libraries or other mods */
    public Bundle(Host host, Collection<String> hostClasses) {
        this.host = host;
        for (String name : hostClasses) taken.add(pack(name));
    }

    private static String pack(String name) {
        return name.substring(0, Math.max(0, name.lastIndexOf('/')));
    }

    /** Adds a translated mod and the ones inside it. */
    public void add(Path jar) throws IOException {
        listed.add(read(Files.readAllBytes(jar), jar.getFileName().toString()));
    }

    /** Returns the id of the mod. */
    private String read(byte[] jar, String fileName) throws IOException {
        Part part = new Part();
        List<byte[]> nested = new ArrayList<>();
        List<String> nestedNames = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                String name = entry.getName();
                if (entry.isDirectory() || name.startsWith("META-INF/versions/") || name.equals("META-INF/MANIFEST.MF")) continue;
                byte[] content = Files2.readAll(zip);
                if (name.endsWith(".jar") && (name.startsWith("META-INF/jars/") || name.startsWith("META-INF/jarjar/"))) {
                    nested.add(content);
                    nestedNames.add(name.substring(name.lastIndexOf('/') + 1));
                } else if (name.endsWith(".class")) {
                    // Files in no package, and the description of a Java module, have no place in a mod.
                    if (name.contains("/") && !name.endsWith("module-info.class")) part.classes.put(name.substring(0, name.length() - 6), content);
                } else {
                    part.others.put(name, content);
                }
            }
        }
        byte[] description = part.others.remove("fabric.mod.json");
        try {
            Object json = description == null ? null : Json.parse(new String(description, StandardCharsets.UTF_8));
            if (json instanceof List) json = ((List<?>) json).get(0);
            part.json = new LinkedHashMap<>();
            if (json instanceof Map) {
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) json).entrySet()) part.json.put(entry.getKey().toString(), entry.getValue());
            }
        } catch (RuntimeException e) {
            part.json = new LinkedHashMap<>();
        }
        part.json.putIfAbsent("id", fileName.replaceAll("\\.jar$", "").toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_-]", "_"));
        part.version = McVersion.parse(String.valueOf(part.json.get("version")));
        Part before = parts.get(part.id());
        if (before == null || before.version != null && part.version != null && before.version.compareTo(part.version) < 0) {
            parts.put(part.id(), part);
        }
        for (int i = 0; i < nested.size(); i++) read(nested.get(i), nestedNames.get(i));
        return part.id();
    }

    /**
     * @param fabricLoader Fabric's own loader file, for the parts of it that mods talk to
     * @param names what Fabric's ids are called here, one per line with a tab in between, or null when nothing is hidden
     * @param packVersion the {@code pack_version} the game gives in its version.json, or null
     */
    public void write(Path out, Path fabricLoader, String names, Object packVersion) throws IOException {
        Map<String, byte[]> classes = new TreeMap<>();
        Map<String, byte[]> others = new TreeMap<>();
        Set<String> configs = new LinkedHashSet<>();
        addFabric(fabricLoader, classes, others, configs);
        StringBuilder index = new StringBuilder();
        for (Part part : parts.values()) {
            for (Map.Entry<String, byte[]> entry : part.classes.entrySet()) {
                if (!taken.contains(pack(entry.getKey()))) classes.putIfAbsent(entry.getKey(), OtherSide.remove(entry.getValue(), host.side));
            }
            addMixins(part, others, configs);
            for (Map.Entry<String, byte[]> entry : part.others.entrySet()) {
                byte[] there = others.get(entry.getKey());
                byte[] joined = there == null ? entry.getValue() : Merge.join(entry.getKey(), there, entry.getValue());
                if (joined != null) others.put(entry.getKey(), joined);
            }
            String folder = part.id().replaceAll("[^A-Za-z0-9_.-]", "_");
            index.append(folder).append('\n');
            others.put(DATA + folder + "/fabric.mod.json", Json.write(part.json).getBytes(StandardCharsets.UTF_8));
        }
        others.put(DATA + "index.txt", index.toString().getBytes(StandardCharsets.UTF_8));
        others.put(DATA + "names.txt", (names == null ? "" : names).getBytes(StandardCharsets.UTF_8));
        checkServices(others, classes.keySet());
        others.put("pack.mcmeta", Json.write(packDescription(packVersion)).getBytes(StandardCharsets.UTF_8));
        describe(classes, others, configs);

        Files.createDirectories(out.toAbsolutePath().getParent());
        Path half = Files.createTempFile(out.toAbsolutePath().getParent(), "packing-", ".part");
        try {
            try (OutputStream stream = Files.newOutputStream(half); ZipOutputStream zip = new ZipOutputStream(stream)) {
                zip.setLevel(1);
                put(zip, "META-INF/MANIFEST.MF", others.remove("META-INF/MANIFEST.MF"));
                for (Map.Entry<String, byte[]> entry : classes.entrySet()) put(zip, entry.getKey() + ".class", entry.getValue());
                for (Map.Entry<String, byte[]> entry : others.entrySet()) put(zip, entry.getKey(), entry.getValue());
            }
            Files.move(half, out, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(half);
        }
    }

    private static void put(ZipOutputStream zip, String name, byte[] content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content);
        zip.closeEntry();
    }

    /** Two mods can use the same name for different lists of mixins. */
    private void addMixins(Part part, Map<String, byte[]> others, Set<String> configs) {
        Object mixins = part.json.get("mixins");
        for (Object entry : mixins instanceof List ? (List<?>) mixins : new ArrayList<>()) {
            Object side = entry instanceof Map ? ((Map<?, ?>) entry).get("environment") : null;
            String file = String.valueOf(entry instanceof Map ? ((Map<?, ?>) entry).get("config") : entry);
            byte[] content = part.others.remove(file);
            if (content == null || side != null && !side.equals("*") && !side.equals(host.side.key())) continue;
            String name = others.containsKey(file) ? part.id() + "." + file : file;
            others.put(name, content);
            configs.add(name);
        }
    }

    /** What mods expect to find when they run on Fabric. */
    private void addFabric(Path fabricLoader, Map<String, byte[]> classes, Map<String, byte[]> others, Set<String> configs) throws IOException {
        boolean extras = !taken.contains("com/llamalad7/mixinextras");
        try (InputStream file = Files.newInputStream(fabricLoader); ZipInputStream zip = new ZipInputStream(file)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                String name = entry.getName();
                if (name.endsWith(".class") && isForMods(name)) {
                    classes.put(name.substring(0, name.length() - 6), Files2.readAll(zip));
                } else if (extras && name.matches("META-INF/jars/mixinextras-.*\\.jar")) {
                    try (ZipInputStream inner = new ZipInputStream(new ByteArrayInputStream(Files2.readAll(zip)))) {
                        for (ZipEntry e; (e = inner.getNextEntry()) != null; ) {
                            if (e.getName().endsWith(".class") && e.getName().contains("/")) {
                                classes.put(e.getName().substring(0, e.getName().length() - 6), Files2.readAll(inner));
                            }
                        }
                    }
                    others.put("ultimateloader.mixinextras.json", ("{\"required\": true, \"package\": \"" + IN_GAME.replace('/', '.') + "extras\", \"plugin\": \""
                            + IN_GAME.replace('/', '.') + "ExtrasStart\", \"compatibilityLevel\": \"JAVA_8\"}").getBytes(StandardCharsets.UTF_8));
                    configs.add("ultimateloader.mixinextras.json");
                }
            }
        }
        // Our own part. Its helpers move along, because inside the game this loader's classes cannot be seen.
        Remapper moved = new Remapper(Opcodes.ASM9) {
            @Override
            public String map(String name) {
                return name.startsWith(HELPERS) ? IN_GAME + "util/" + name.substring(HELPERS.length()) : name;
            }
        };
        for (String line : new String(own(STORED + "list.txt"), StandardCharsets.UTF_8).split("\\R")) {
            if (!line.isEmpty()) addOwn(line, own(STORED + line + ".class.bin"), moved, classes);
        }
        for (String helper : new String[] {"Json", "Json$1", "Json$Reader"}) {
            byte[] content = own("/" + HELPERS + helper + ".class");
            if (content != null) addOwn(HELPERS + helper, content, moved, classes);
        }
    }

    private static boolean isForMods(String name) {
        if (!name.startsWith("net/fabricmc/")) return false;
        return !name.matches("net/fabricmc/loader/impl/(?:lib|launch|game|gui|discovery|transformer|entrypoint)/.*") && !name.startsWith("net/fabricmc/loader/impl/FabricLoaderImpl")
                && !name.startsWith("net/fabricmc/loader/impl/ObjectShareImpl");
    }

    private static void addOwn(String name, byte[] content, Remapper moved, Map<String, byte[]> classes) {
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(content).accept(new ClassRemapper(writer, moved), 0);
        classes.put(moved.map(name), writer.toByteArray());
    }

    private static byte[] own(String path) throws IOException {
        try (InputStream in = Bundle.class.getResourceAsStream(path)) {
            return in == null ? null : Files2.readAll(in);
        }
    }

    /** A module that names a class it does not have is refused. */
    private static void checkServices(Map<String, byte[]> others, Set<String> classes) {
        for (String path : new ArrayList<>(others.keySet())) {
            if (!path.startsWith("META-INF/services/")) continue;
            StringBuilder left = new StringBuilder();
            for (String line : new String(others.get(path), StandardCharsets.UTF_8).split("\\R")) {
                String name = line.replaceAll("#.*", "").trim();
                if (!name.isEmpty() && classes.contains(name.replace('.', '/'))) left.append(name).append('\n');
            }
            if (left.length() == 0) others.remove(path);
            else others.put(path, left.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static Map<String, Object> packDescription(Object version) {
        Map<String, Object> pack = new LinkedHashMap<>();
        pack.put("description", "Fabric mods, brought over by Ultimate Loader");
        if (version instanceof Map) {
            Map<?, ?> v = (Map<?, ?>) version;
            if (v.get("resource_major") != null) {
                List<Object> from = new ArrayList<>();
                from.add(v.get("data_major") instanceof Number && ((Number) v.get("data_major")).intValue() < ((Number) v.get("resource_major")).intValue()
                        ? v.get("data_major") : v.get("resource_major"));
                from.add(0);
                pack.put("min_format", from);
                pack.put("max_format", 9999);
            } else {
                pack.put("pack_format", v.get("resource"));
                Map<String, Object> range = new LinkedHashMap<>();
                range.put("min_inclusive", 1);
                range.put("max_inclusive", 9999);
                pack.put("supported_formats", range);
            }
        } else {
            pack.put("pack_format", version == null ? 4 : version);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("pack", pack);
        return root;
    }

    /** The mods as Forge and NeoForge want them described. */
    private void describe(Map<String, byte[]> classes, Map<String, byte[]> others, Set<String> configs) {
        boolean neo = host.loader == Loader.NEOFORGE && host.game.atLeast("1.20.2");
        StringBuilder toml = new StringBuilder("modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"Each mod has its own\"\n");
        Set<String> used = new TreeSet<>();
        for (String id : listed) {
            Part part = parts.get(id);
            String forge = forgeId(id);
            while (!used.add(forge)) forge = forgeId(forge.substring(0, Math.min(forge.length(), 60)) + "_x");
            toml.append("\n[[mods]]\nmodId=").append(quote(forge)).append("\nversion=").append(quote(text(part, "version", "0")))
                    .append("\ndisplayName=").append(quote(text(part, "name", id))).append("\ndescription=").append(quote(text(part, "description", "")))
                    .append("\ndisplayTest=\"IGNORE_ALL_VERSION\"\n");
            String entry = IN_GAME + "mods/" + forge;
            classes.put(entry, entryClass(entry, forge, neo));
        }
        for (String config : configs) toml.append("\n[[mixins]]\nconfig=").append(quote(config)).append('\n');
        others.put(neo && host.game.atLeast("1.20.5") ? "META-INF/neoforge.mods.toml" : "META-INF/mods.toml", toml.toString().getBytes(StandardCharsets.UTF_8));

        StringBuilder manifest = new StringBuilder("Manifest-Version: 1.0\r\n");
        line(manifest, "Automatic-Module-Name: ultimateloader.fabricmods");
        line(manifest, "FMLModType: MOD");
        if (!neo || host.game.before("1.20.5")) line(manifest, "MixinConfigs: " + String.join(",", configs));
        others.put("META-INF/MANIFEST.MF", manifest.append("\r\n").toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Lines in a manifest may have 72 bytes. */
    private static void line(StringBuilder manifest, String text) {
        for (int at = 0; at < text.length(); ) {
            int size = Math.min(at == 0 ? 70 : 69, text.length() - at);
            manifest.append(at == 0 ? "" : " ").append(text, at, at + size).append("\r\n");
            at += size;
        }
    }

    static String forgeId(String id) {
        String forge = id.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        if (!forge.matches("[a-z].*")) forge = "m" + forge;
        if (forge.length() < 2) forge += "_";
        return forge.substring(0, Math.min(64, forge.length()));
    }

    private static String text(Part part, String key, String otherwise) {
        Object value = part.json.get(key);
        return value == null || value.toString().isEmpty() ? otherwise : value.toString();
    }

    private static String quote(String text) {
        return Json.write(text).trim();
    }

    /** Forge looks for one marked class per mod. The mods themselves are started elsewhere. */
    private static byte[] entryClass(String name, String id, boolean neo) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        AnnotationVisitor mark = writer.visitAnnotation(neo ? "Lnet/neoforged/fml/common/Mod;" : "Lnet/minecraftforge/fml/common/Mod;", true);
        mark.visit("value", id);
        mark.visitEnd();
        MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }
}
