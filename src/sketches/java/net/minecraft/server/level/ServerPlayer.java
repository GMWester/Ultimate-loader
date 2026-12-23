package net.minecraft.server.level;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.player.Player;

/** A sketch. */
public class ServerPlayer extends Player {
    public ServerGamePacketListenerImpl connection;
}
