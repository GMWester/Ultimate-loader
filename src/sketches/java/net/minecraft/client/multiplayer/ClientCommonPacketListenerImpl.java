package net.minecraft.client.multiplayer;

import net.minecraft.network.protocol.Packet;

/** A sketch. */
public abstract class ClientCommonPacketListenerImpl {
    public native void send(Packet<?> packet);
}
