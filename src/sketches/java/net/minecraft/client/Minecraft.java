package net.minecraft.client;

import net.minecraft.client.multiplayer.ClientPacketListener;

/** A sketch. */
public class Minecraft {
    public static native Minecraft getInstance();

    public native ClientPacketListener getConnection();
}
