package net.neoforged.neoforge.client.gui;

import net.minecraft.client.gui.screens.Screen;
import net.neoforged.fml.ModContainer;

/** A sketch. */
public interface IConfigScreenFactory {
    Screen createScreen(ModContainer mod, Screen parent);
}
