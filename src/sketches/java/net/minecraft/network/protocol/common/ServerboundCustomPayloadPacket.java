package net.minecraft.network.protocol.common;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** A sketch. */
public class ServerboundCustomPayloadPacket implements Packet<Object> {
    public ServerboundCustomPayloadPacket(CustomPacketPayload payload) {}
}
