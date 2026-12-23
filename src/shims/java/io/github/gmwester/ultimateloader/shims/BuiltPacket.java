package io.github.gmwester.ultimateloader.shims;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** A packet a mod has put together from bytes, before it is sent. */
public final class BuiltPacket {
    private final NetworkDirection direction;
    private final ResourceLocation name;
    private final FriendlyByteBuf data;

    BuiltPacket(NetworkDirection direction, ResourceLocation name, FriendlyByteBuf data) {
        this.direction = direction;
        this.name = name;
        this.data = data;
    }

    public Packet<?> getThis() {
        RawPayload payload = new RawPayload(new CustomPacketPayload.Type<>(name), data);
        return direction == NetworkDirection.PLAY_TO_SERVER ? new ServerboundCustomPayloadPacket(payload) : new ClientboundCustomPayloadPacket(payload);
    }

    public FriendlyByteBuf getInternalData() {
        return data;
    }

    public ResourceLocation getName() {
        return name;
    }

    public int getIndex() {
        return Integer.MAX_VALUE;
    }

    public NetworkDirection getDirection() {
        return direction;
    }
}
