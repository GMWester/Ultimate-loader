package io.github.gmwester.ultimateloader.shims;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;

/** Something a mod draws over the game, as Forge had it. */
public interface HudOverlay {
    void render(Gui gui, GuiGraphics graphics, float partialTick, int width, int height);
}
