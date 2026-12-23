package net.minecraft.core;

import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

/** A sketch. */
public interface Registry<T> {
    Holder<T> wrapAsHolder(T value);

    static <V, T extends V> T register(Registry<V> registry, String name, T value) {
        return value;
    }

    static <V, T extends V> T register(Registry<V> registry, ResourceLocation name, T value) {
        return value;
    }

    static <V, T extends V> T register(Registry<V> registry, ResourceKey<V> name, T value) {
        return value;
    }
}
