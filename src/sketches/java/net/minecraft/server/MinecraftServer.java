package net.minecraft.server;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** A sketch. */
public abstract class MinecraftServer {
    public native ServerLevel getLevel(ResourceKey<Level> dimension);
}
