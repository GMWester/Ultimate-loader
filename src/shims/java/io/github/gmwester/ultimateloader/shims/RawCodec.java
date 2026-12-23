package io.github.gmwester.ultimateloader.shims;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Turns {@link RawPayload} into bytes and back. */
public final class RawCodec implements StreamCodec<RegistryFriendlyByteBuf, RawPayload> {
    private final CustomPacketPayload.Type<RawPayload> type;

    RawCodec(CustomPacketPayload.Type<RawPayload> type) {
        this.type = type;
    }

    @Override
    public RawPayload decode(RegistryFriendlyByteBuf from) {
        return RawPayload.read(type, from);
    }

    @Override
    public void encode(RegistryFriendlyByteBuf to, RawPayload payload) {
        payload.write(to);
    }
}
