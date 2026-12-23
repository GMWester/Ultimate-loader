package io.github.gmwester.ultimateloader.shims;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** Gives everyone who used to draw over the game one place of their own there, above everything else. */
public final class FabricHud extends Event<HudCallback> implements HudElement {
    private static FabricHud only;

    private final List<HudCallback> callbacks = new CopyOnWriteArrayList<>();

    public static synchronized Event<HudCallback> event() {
        if (only == null) {
            only = new FabricHud();
            HudElementRegistry.addLast(Names.of("ultimateloader", "older_mods"), only);
        }
        return only;
    }

    @Override
    public void register(HudCallback callback) {
        callbacks.add(callback);
    }

    // In 26.1 and 26.2.
    public void extractRenderState(GuiGraphics graphics, DeltaTracker tracker) {
        for (HudCallback callback : callbacks) callback.onHudRender(graphics, tracker);
    }

    // Later.
    public void extractRenderState(GuiGraphics graphics) {
        extractRenderState(graphics, Minecraft.getInstance().getDeltaTracker());
    }
}
