package io.github.gmwester.ultimateloader.bridge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.ModOrigin;

/** One Fabric mod under Forge or NeoForge. */
public final class BridgeMod implements ModContainer {
    private final Map<String, Object> json;
    private final BridgeMetadata metadata;
    private final Path root;

    BridgeMod(Map<String, Object> json, Path root) {
        this.json = json;
        this.metadata = new BridgeMetadata(json);
        this.root = root;
    }

    /** Pairs of language and what to start. */
    List<String[]> entrypoints(String key) {
        List<String[]> entries = new ArrayList<>();
        Object groups = json.get("entrypoints");
        Object group = groups instanceof Map ? ((Map<?, ?>) groups).get(key) : null;
        for (Object entry : group instanceof List ? (List<?>) group : group == null ? Collections.emptyList() : Collections.singletonList(group)) {
            if (entry instanceof Map) {
                Object adapter = ((Map<?, ?>) entry).get("adapter");
                entries.add(new String[] {adapter == null ? "default" : adapter.toString(), String.valueOf(((Map<?, ?>) entry).get("value"))});
            } else {
                entries.add(new String[] {"default", entry.toString()});
            }
        }
        return entries;
    }

    String languageAdapter(String name) {
        Object adapters = json.get("languageAdapters");
        Object type = adapters instanceof Map ? ((Map<?, ?>) adapters).get(name) : null;
        return type == null ? null : type.toString();
    }

    @Override
    public ModMetadata getMetadata() {
        return metadata;
    }

    public List<Path> getRootPaths() {
        return Collections.singletonList(root);
    }

    @Override
    @Deprecated
    public Path getRootPath() {
        return root;
    }

    @Override
    @Deprecated
    public Path getPath(String file) {
        return root.resolve(file);
    }

    public ModOrigin getOrigin() {
        return new ModOrigin() {
            @Override
            public Kind getKind() {
                return Kind.PATH;
            }

            @Override
            public List<Path> getPaths() {
                String jar = System.getProperty("ultimateloader.fabricJar");
                return jar == null ? Collections.<Path>emptyList() : Collections.singletonList(java.nio.file.Paths.get(jar));
            }

            @Override
            public String getParentModId() {
                throw new UnsupportedOperationException();
            }

            @Override
            public String getParentSubLocation() {
                throw new UnsupportedOperationException();
            }
        };
    }

    public Optional<ModContainer> getContainingMod() {
        return Optional.empty();
    }

    public Collection<ModContainer> getContainedMods() {
        return Collections.emptyList();
    }

    @Override
    public String toString() {
        return metadata.getId() + " " + metadata.getVersion();
    }
}
