package io.github.gmwester.ultimateloader.mod;

/** The mod loaders a mod can be made for. */
public enum Loader {
    FABRIC("Fabric"),
    QUILT("Quilt"),
    FORGE("Forge"),
    NEOFORGE("NeoForge"),
    LITELOADER("LiteLoader"),
    RIFT("Rift"),
    MODLOADER("ModLoader");

    public final String title;

    Loader(String title) {
        this.title = title;
    }

    /** Fabric and Quilt share their mods' form, and so do Forge and NeoForge. */
    public boolean isFabricLike() {
        return this == FABRIC || this == QUILT;
    }

    public boolean isForgeLike() {
        return this == FORGE || this == NEOFORGE;
    }

    /** Returns null for a name nobody uses. */
    public static Loader named(String name) {
        for (Loader loader : values()) {
            if (loader.name().equalsIgnoreCase(name)) return loader;
        }
        return null;
    }
}
