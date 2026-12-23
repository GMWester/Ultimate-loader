package io.github.gmwester.ultimateloader.shims;

import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/** What a mod does with bytes from a player. */
public interface ServerHandler {
    void receive(MinecraftServer server, ServerPlayer player, ServerGamePacketListenerImpl connection, FriendlyByteBuf data, PacketSender sender);
}
