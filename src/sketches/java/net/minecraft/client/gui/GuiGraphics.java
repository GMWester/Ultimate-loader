package net.minecraft.client.gui;

import net.minecraft.resources.ResourceLocation;

/** A sketch. */
public class GuiGraphics {
    public native int guiWidth();

    public native int guiHeight();

    public native void blit(ResourceLocation texture, int x, int y, int u, int v, int width, int height);

    public native void blitSprite(ResourceLocation sprite, int x, int y, int width, int height);
}
