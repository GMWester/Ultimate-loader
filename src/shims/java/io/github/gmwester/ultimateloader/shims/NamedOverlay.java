package io.github.gmwester.ultimateloader.shims;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;

/** A part of the screen with its name. There is only one for each name, because mods compare them directly. */
public final class NamedOverlay {
    private static final Map<ResourceLocation, NamedOverlay> ALL = new ConcurrentHashMap<>();

    private final ResourceLocation id;

    private NamedOverlay(ResourceLocation id) {
        this.id = id;
    }

    public static NamedOverlay of(ResourceLocation id) {
        return ALL.computeIfAbsent(id, NamedOverlay::new);
    }

    public ResourceLocation id() {
        return id;
    }
}
