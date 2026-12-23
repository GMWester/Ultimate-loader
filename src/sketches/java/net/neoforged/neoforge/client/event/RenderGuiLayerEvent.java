package net.neoforged.neoforge.client.event;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;

/** A sketch. */
public abstract class RenderGuiLayerEvent extends Event {
    public native ResourceLocation getName();
}
