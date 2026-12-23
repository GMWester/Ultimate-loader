package net.neoforged.neoforge.client.event;

import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;

/** A sketch. */
public class RegisterGuiLayersEvent extends Event {
    public native void registerBelowAll(ResourceLocation id, LayeredDraw.Layer layer);

    public native void registerBelow(ResourceLocation other, ResourceLocation id, LayeredDraw.Layer layer);

    public native void registerAbove(ResourceLocation other, ResourceLocation id, LayeredDraw.Layer layer);

    public native void registerAboveAll(ResourceLocation id, LayeredDraw.Layer layer);
}
