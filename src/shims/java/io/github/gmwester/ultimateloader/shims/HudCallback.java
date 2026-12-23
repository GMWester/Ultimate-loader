package io.github.gmwester.ultimateloader.shims;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;

/** How Fabric's mods drew over the game until 1.21.11. */
public interface HudCallback {
    void onHudRender(GuiGraphics graphics, DeltaTracker tracker);
}
