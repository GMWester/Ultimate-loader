package io.github.gmwester.ultimateloader.shims;

import com.mojang.serialization.Lifecycle;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

/** Where mods put what they add to the game. */
public final class Registers {
    private static MappedRegistry<Object> gone;

    private Registers() {}

    /** Some kinds of things are no longer made by code. What a mod has of those goes here, where nobody looks for it, and the rest of the mod works. */
    public static synchronized Registry<Object> gone() {
        if (gone == null) gone = new MappedRegistry<>(ResourceKey.createRegistryKey(ResourceLocation.tryParse("ultimateloader:gone")), Lifecycle.stable());
        return gone;
    }

    public static Object register(Registry<Object> registry, String name, Object value) {
        return register(registry, ResourceLocation.tryParse(name), value);
    }

    /** Forge let mods add to some registries for as long as the game was loading. NeoForge closes all of them early. */
    public static Object register(Registry<Object> registry, ResourceLocation name, Object value) {
        MappedRegistry<Object> closed = closed(registry);
        if (closed == null) return Registry.register(registry, name, value);
        closed.frozen = false;
        try {
            return finish(closed, Registry.register(registry, name, value));
        } finally {
            closed.frozen = true;
        }
    }

    public static Object register(Registry<Object> registry, ResourceKey<Object> name, Object value) {
        MappedRegistry<Object> closed = closed(registry);
        if (closed == null) return Registry.register(registry, name, value);
        closed.frozen = false;
        try {
            return finish(closed, Registry.register(registry, name, value));
        } finally {
            closed.frozen = true;
        }
    }

    private static MappedRegistry<Object> closed(Registry<Object> registry) {
        return registry instanceof MappedRegistry && ((MappedRegistry<Object>) registry).frozen ? (MappedRegistry<Object>) registry : null;
    }

    /** What closing the registry would have done for the new entry. */
    private static Object finish(MappedRegistry<Object> registry, Object value) {
        Holder<Object> holder = registry.wrapAsHolder(value);
        if (holder instanceof Holder.Reference) ((Holder.Reference<Object>) holder).bindValue(value);
        return value;
    }
}
