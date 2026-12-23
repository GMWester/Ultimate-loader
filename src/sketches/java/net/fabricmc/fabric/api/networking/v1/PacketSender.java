package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** A sketch. */
public interface PacketSender {
    void sendPacket(CustomPacketPayload payload);
}
