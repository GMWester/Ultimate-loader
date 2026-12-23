package io.github.gmwester.ultimateloader.shims;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** The way from the client to the server. In a class of its own, because servers do not have what it uses. */
final class ToServer {
    private ToServer() {}

    static void send(CustomPacketPayload payload) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection != null) ((ClientCommonPacketListenerImpl) connection).send(new ServerboundCustomPayloadPacket(payload));
    }
}
