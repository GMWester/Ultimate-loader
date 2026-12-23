package net.minecraft.client;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;

/** A sketch. */
public class Minecraft {
    public static native Minecraft getInstance();

    public native ClientPacketListener getConnection();

    public Gui gui;
    public MultiPlayerGameMode gameMode;

    public native Window getWindow();

    public DeltaTracker getDeltaTracker() {
        return null;
    }
}
