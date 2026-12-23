package net.neoforged.neoforge.event;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;

/** A sketch. */
public class AddServerReloadListenersEvent {
    public native void addListener(ResourceLocation name, PreparableReloadListener listener);
}
