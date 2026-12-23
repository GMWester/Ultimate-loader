package net.minecraft.client.gui;

import net.minecraft.client.DeltaTracker;

/** A sketch. */
public class LayeredDraw {
    public interface Layer {
        void render(GuiGraphics graphics, DeltaTracker tracker);
    }
}
