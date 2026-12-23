package net.minecraft.core;

/** A sketch. */
public interface RegistryAccess extends HolderLookup.Provider {
    static Frozen fromRegistryOfRegistries(Registry<? extends Registry<?>> registries) { throw new AssertionError(); }

    /** A sketch. */
    interface Frozen extends RegistryAccess { }
}
