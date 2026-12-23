package io.github.gmwester.ultimateloader.shims;

import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.FriendlyByteBuf;

/** What a mod does with bytes from the server. */
public interface ClientHandler {
    void receive(Minecraft client, ClientPacketListener connection, FriendlyByteBuf data, PacketSender sender);
}
