package net.minecraft.network;

import net.minecraft.network.protocol.Packet;

/** A sketch. */
public class Connection {
    public native void send(Packet<?> packet);
}
