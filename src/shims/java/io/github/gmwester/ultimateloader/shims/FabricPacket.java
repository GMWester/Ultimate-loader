package io.github.gmwester.ultimateloader.shims;

import net.minecraft.network.FriendlyByteBuf;

/** Fabric's first try at packets with a type of their own, from 1.19.4 to 1.20.4. */
public interface FabricPacket {
    void write(FriendlyByteBuf buffer);

    PacketType<?> getType();
}
