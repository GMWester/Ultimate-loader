package io.github.gmwester.ultimateloader.mod;

import io.github.gmwester.ultimateloader.version.VersionRange;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What a mod says about itself, in one form for every loader. */
public final class ModInfo {
    /** A class, method or field a loader starts the mod through. */
    public static final class Entrypoint {
        public final String adapter;
        public final String value;

        public Entrypoint(String adapter, String value) {
            this.adapter = adapter;
            this.value = value;
        }

        @Override
        public String toString() {
            return adapter.equals("default") ? value : adapter + ":" + value;
        }
    }

    /** A file listing mixins, and the side it is for: "client", "server" or "*". */
    public static final class MixinFile {
        public final String file;
        public final String side;

        public MixinFile(String file, String side) {
            this.file = file;
            this.side = side;
        }

        @Override
        public String toString() {
            return side.equals("*") ? file : file + " (" + side + ")";
        }
    }

    public static final class Dependency {
        public final String id;
        public final String range;
        public final boolean required;

        public Dependency(String id, String range, boolean required) {
            this.id = id;
            this.range = range;
            this.required = required;
        }
    }

    public final Loader loader;
    public String id = "";
    public String name = "";
    public String version = "";
    public String description = "";
    /** Minecraft versions it says it works with. */
    public VersionRange game = VersionRange.UNKNOWN;
    /** "client", "server" or "*". */
    public String side = "*";
    public final List<Dependency> depends = new ArrayList<>();
    public final List<String> provides = new ArrayList<>();
    public final Map<String, List<Entrypoint>> entrypoints = new LinkedHashMap<>();
    public final List<MixinFile> mixins = new ArrayList<>();
    /** The access widener or access transformer inside the jar, or null. */
    public String accessRules;
    public final List<String> nestedJars = new ArrayList<>();
    /** The file inside the jar this was read from. */
    public String source = "";

    public ModInfo(Loader loader) {
        this.loader = loader;
    }

    /** Ids of other mods it cannot start without. Minecraft itself is not listed. */
    public List<String> requiredIds() {
        List<String> ids = new ArrayList<>();
        for (Dependency dependency : depends) {
            if (dependency.required && !dependency.id.equals("minecraft") && !dependency.id.equals("java")) {
                ids.add(dependency.id);
            }
        }
        return ids;
    }

    public String title() {
        return name.isEmpty() ? id : name;
    }

    @Override
    public String toString() {
        return loader.title + " mod " + id + " " + version;
    }
}
