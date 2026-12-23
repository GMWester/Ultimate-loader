package io.github.gmwester.ultimateloader.bridge;

import io.github.gmwester.ultimateloader.util.Json;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.LanguageAdapterException;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;

/** The Fabric mods inside this file, and the ways into them. */
public final class FabricMods {
    /** One line per mod: its folder under {@code ultimateloader/fabric/}. */
    private static final String INDEX = "/ultimateloader/fabric/index.txt";

    private final Map<String, BridgeMod> byId = new LinkedHashMap<>();
    private final List<BridgeMod> all = new ArrayList<>();
    private final Map<String, LanguageAdapter> adapters = new HashMap<>();
    private final Map<String, Object> made = new HashMap<>();
    private final Path root = root();

    public FabricMods() {
        for (String folder : lines(INDEX)) {
            try {
                Map<String, Object> json = Json.parseObject(text("/ultimateloader/fabric/" + folder + "/fabric.mod.json"));
                BridgeMod mod = new BridgeMod(json, root);
                all.add(mod);
                byId.putIfAbsent(mod.getMetadata().getId(), mod);
                for (String id : mod.getMetadata().getProvides()) byId.putIfAbsent(id, mod);
            } catch (RuntimeException e) {
                FabricStart.say("A mod could not be read: " + folder + " (" + e + ")");
            }
        }
        for (String[] builtIn : new String[][] {{"minecraft", "Minecraft", System.getProperty("ultimateloader.game", "0")},
                {"fabricloader", "Fabric Loader", System.getProperty("ultimateloader.fabricLoader", "0")},
                {"java", "Java", System.getProperty("java.specification.version", "8")}}) {
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("id", builtIn[0]);
            json.put("name", builtIn[1]);
            json.put("version", builtIn[2]);
            BridgeMod mod = new BridgeMod(json, root);
            all.add(mod);
            byId.putIfAbsent(builtIn[0], mod);
        }
        adapters.put("default", LanguageAdapter.getDefault());
    }

    static List<String> lines(String resource) {
        String text = text(resource);
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\n")) {
            if (!line.isEmpty()) lines.add(line);
        }
        return lines;
    }

    private static String text(String resource) {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(FabricMods.class.getResourceAsStream(resource), StandardCharsets.UTF_8))) {
            return in.lines().collect(Collectors.joining("\n"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path root() {
        String jar = System.getProperty("ultimateloader.fabricJar");
        try {
            if (jar != null) return FileSystems.newFileSystem(Paths.get(jar), (ClassLoader) null).getPath("/");
        } catch (IOException | RuntimeException e) {
            FabricStart.say("The files of the Fabric mods cannot be reached: " + e);
        }
        return gameDir();
    }

    /** Fabric mods first, and then what the real loader has. */
    public synchronized BridgeMod find(String id) {
        BridgeMod mod = byId.get(id);
        String version = mod == null ? hostVersion(id) : null;
        if (version == null) return mod;
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", id);
        json.put("version", version);
        byId.put(id, mod = new BridgeMod(json, root));
        return mod;
    }

    public Collection<BridgeMod> all() {
        return all;
    }

    public static boolean isClient() {
        return !"server".equals(System.getProperty("ultimateloader.side"));
    }

    public static Path gameDir() {
        return Paths.get(System.getProperty("ultimateloader.gameDir", ".")).toAbsolutePath().normalize();
    }

    public static Path configDir() {
        Path config = gameDir().resolve("config");
        try {
            Files.createDirectories(config);
        } catch (IOException e) {
            // The mod that wants to write there will say so.
        }
        return config;
    }

    /** The version of a mod the real loader has, or null. Its list exists only once it is done looking for them. */
    private static String hostVersion(String id) {
        for (String list : new String[] {"net.neoforged.fml.ModList", "net.minecraftforge.fml.ModList"}) {
            try {
                Class<?> type = Class.forName(list, false, FabricMods.class.getClassLoader());
                Object mods = type.getMethod("get").invoke(null);
                if (mods == null) return null;
                // Forge allows no dashes in names, so what Fabric mods call "fabric-api" is "fabric_api" there.
                for (String name : new String[] {id, id.replace('-', '_')}) {
                    if (!(Boolean) type.getMethod("isLoaded", String.class).invoke(mods, name)) continue;
                    Object container = ((java.util.Optional<?>) type.getMethod("getModContainerById", String.class).invoke(mods, name)).orElse(null);
                    if (container == null) return "0";
                    Object info = container.getClass().getMethod("getModInfo").invoke(container);
                    for (Class<?> c : info.getClass().getInterfaces()) {
                        if (c.getName().endsWith(".IModInfo")) return String.valueOf(c.getMethod("getVersion").invoke(info));
                    }
                    return "0";
                }
                return null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                // The other one, then.
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public synchronized <T> List<EntrypointContainer<T>> entrypoints(String key, Class<T> type) {
        List<EntrypointContainer<T>> found = new ArrayList<>();
        for (BridgeMod mod : all) {
            for (String[] entry : mod.entrypoints(key)) {
                String known = mod.getMetadata().getId() + " " + type.getName() + " " + entry[0] + " " + entry[1];
                Object made = this.made.get(known);
                if (made == null) {
                    try {
                        made = adapter(entry[0]).create(mod, entry[1], type);
                    } catch (LanguageAdapterException | RuntimeException | LinkageError e) {
                        FabricStart.failed(mod, key, e);
                        continue;
                    }
                    this.made.put(known, made);
                }
                found.add(new Entry<>((T) made, mod, entry[1]));
            }
        }
        return found;
    }

    /** Languages such as Kotlin bring their own way to start a mod. */
    private LanguageAdapter adapter(String name) throws LanguageAdapterException {
        LanguageAdapter known = adapters.get(name);
        if (known != null) return known;
        for (BridgeMod mod : all) {
            String type = mod.languageAdapter(name);
            if (type == null) continue;
            try {
                known = (LanguageAdapter) Class.forName(type, true, FabricMods.class.getClassLoader()).getDeclaredConstructor().newInstance();
                adapters.put(name, known);
                return known;
            } catch (ReflectiveOperationException e) {
                throw new LanguageAdapterException("The language " + name + " could not be started", e);
            }
        }
        throw new LanguageAdapterException("No mod provides the language " + name);
    }

    private static final class Entry<T> implements EntrypointContainer<T> {
        private final T entry;
        private final ModContainer mod;
        private final String definition;

        Entry(T entry, ModContainer mod, String definition) {
            this.entry = entry;
            this.mod = mod;
            this.definition = definition;
        }

        @Override
        public T getEntrypoint() {
            return entry;
        }

        @Override
        public ModContainer getProvider() {
            return mod;
        }

        public String getDefinition() {
            return definition;
        }
    }
}
