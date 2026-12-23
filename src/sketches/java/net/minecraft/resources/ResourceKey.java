package net.minecraft.resources;

import net.minecraft.core.Registry;

/** A sketch. */
public class ResourceKey<T> {
    public static native <T> ResourceKey<Registry<T>> createRegistryKey(ResourceLocation name);
}
