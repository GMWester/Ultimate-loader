package net.neoforged.neoforge.server;

import net.minecraft.server.MinecraftServer;

/** A sketch. */
public class ServerLifecycleHooks {
    public static native MinecraftServer getCurrentServer();
}
