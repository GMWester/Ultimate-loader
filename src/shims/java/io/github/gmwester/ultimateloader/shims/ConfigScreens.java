package io.github.gmwester.ultimateloader.shims;

import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** Where a mod's settings are found in the list of mods. */
public final class ConfigScreens {
    private ConfigScreens() {}

    public static IConfigScreenFactory of(BiFunction<Minecraft, Screen, Screen> maker) {
        return (mod, parent) -> maker.apply(Minecraft.getInstance(), parent);
    }

    public static IConfigScreenFactory of(Function<Screen, Screen> maker) {
        return (mod, parent) -> maker.apply(parent);
    }
}
