package net.minecraft.core;

import com.mojang.serialization.DynamicOps;
import net.minecraft.resources.RegistryOps;

/** A sketch. */
public interface HolderLookup<T> {
    /** A sketch. */
    interface Provider {
        <V> RegistryOps<V> createSerializationContext(DynamicOps<V> ops);
    }
}
