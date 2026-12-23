package io.github.gmwester.ultimateloader.shims;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

/** Drawing over the game the way Forge's mods do it. */
public final class Hud {
    private Hud() {}

    private static LayeredDraw.Layer layer(HudOverlay overlay) {
        return (graphics, tracker) -> overlay.render(Minecraft.getInstance().gui, graphics, Ticks.part(tracker), graphics.guiWidth(), graphics.guiHeight());
    }

    private static ResourceLocation name(String id) {
        return id.indexOf(':') >= 0 ? ResourceLocation.tryParse(id) : Names.of(ModLoadingContext.get().getActiveNamespace(), id);
    }

    public static void belowAll(RegisterGuiLayersEvent event, String id, HudOverlay overlay) {
        event.registerBelowAll(name(id), layer(overlay));
    }

    public static void below(RegisterGuiLayersEvent event, ResourceLocation other, String id, HudOverlay overlay) {
        event.registerBelow(other, name(id), layer(overlay));
    }

    public static void above(RegisterGuiLayersEvent event, ResourceLocation other, String id, HudOverlay overlay) {
        event.registerAbove(other, name(id), layer(overlay));
    }

    public static void aboveAll(RegisterGuiLayersEvent event, String id, HudOverlay overlay) {
        event.registerAboveAll(name(id), layer(overlay));
    }

    public static NamedOverlay overlay(RenderGuiLayerEvent event) {
        return NamedOverlay.of(event.getName());
    }

    /** Whether hearts and food are shown. */
    public static boolean isSurvival(Gui gui) {
        return Minecraft.getInstance().gameMode.canHurtPlayer();
    }

    /** What the game could draw itself until 1.20.1: a picture whose corners keep their size when it gets bigger. */
    public static void nineSliced(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height, int side, int top, int sourceWidth, int sourceHeight, int u, int v) {
        if (texture.toString().equals("minecraft:textures/gui/widgets.png") && sourceWidth == 200 && v >= 46 && v <= 86) {
            // The game's own buttons. They have pictures of their own now.
            graphics.blitSprite(Names.of("minecraft", v < 66 ? "widget/button_disabled" : v < 86 ? "widget/button" : "widget/button_highlighted"), x, y, width, height);
            return;
        }
        int left = Math.min(side, width / 2);
        int right = Math.min(side, width - left);
        int above = Math.min(top, height / 2);
        int below = Math.min(top, height - above);
        int[][] columns = {{x, left, u, left}, {x + left, width - left - right, u + left, sourceWidth - left - right}, {x + width - right, right, u + sourceWidth - right, right}};
        int[][] rows = {{y, above, v, above}, {y + above, height - above - below, v + above, sourceHeight - above - below}, {y + height - below, below, v + sourceHeight - below, below}};
        for (int[] row : rows) {
            for (int[] column : columns) repeated(graphics, texture, column[0], row[0], column[1], row[1], column[2], row[2], column[3], row[3]);
        }
    }

    public static void nineSliced(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height, int border, int sourceWidth, int sourceHeight, int u, int v) {
        nineSliced(graphics, texture, x, y, width, height, border, border, sourceWidth, sourceHeight, u, v);
    }

    public static void repeated(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height, int u, int v, int sourceWidth, int sourceHeight) {
        if (sourceWidth <= 0 || sourceHeight <= 0) return;
        for (int dx = 0; dx < width; dx += sourceWidth) {
            for (int dy = 0; dy < height; dy += sourceHeight) {
                graphics.blit(texture, x + dx, y + dy, u, v, Math.min(sourceWidth, width - dx), Math.min(sourceHeight, height - dy));
            }
        }
    }
}
