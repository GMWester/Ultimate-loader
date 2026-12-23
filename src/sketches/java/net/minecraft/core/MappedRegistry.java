package net.minecraft.core;

import com.mojang.serialization.Lifecycle;
import net.minecraft.resources.ResourceKey;

/** A sketch. */
public class MappedRegistry<T> implements Registry<T> {
    public boolean frozen;

    public MappedRegistry(ResourceKey<? extends Registry<T>> name, Lifecycle lifecycle) {}

    @Override
    public native Holder<T> wrapAsHolder(T value);
}
