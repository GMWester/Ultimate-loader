package net.fabricmc.fabric.api.client.rendering.v1.hud;

import net.minecraft.resources.ResourceLocation;

public interface HudElementRegistry {
    static void addLast(ResourceLocation id, HudElement element) { }
}
