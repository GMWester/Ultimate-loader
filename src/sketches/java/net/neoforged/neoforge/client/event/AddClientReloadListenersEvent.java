package net.neoforged.neoforge.client.event;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;

/** A sketch. */
public class AddClientReloadListenersEvent {
    public native void addListener(ResourceLocation name, PreparableReloadListener listener);
}
