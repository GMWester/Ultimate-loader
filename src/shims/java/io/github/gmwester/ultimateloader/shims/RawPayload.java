package io.github.gmwester.ultimateloader.shims;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** What went through a channel until 1.20.4: bytes that only the mod understands. */
public final class RawPayload implements CustomPacketPayload {
    private final CustomPacketPayload.Type<RawPayload> type;
    private final ByteBuf data;

    RawPayload(CustomPacketPayload.Type<RawPayload> type, ByteBuf data) {
        this.type = type;
        this.data = data;
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return type;
    }

    /** Sending it to one player after the other must not use it up. */
    void write(ByteBuf to) {
        to.writeBytes(data.slice());
    }

    /** Within one program packets are handed over as they are, so every reader gets a copy. */
    FriendlyByteBuf read() {
        return new FriendlyByteBuf(data.copy());
    }

    static RawPayload read(CustomPacketPayload.Type<RawPayload> type, ByteBuf from) {
        ByteBuf data = Unpooled.buffer(from.readableBytes());
        data.writeBytes(from, from.readableBytes());
        return new RawPayload(type, data);
    }
}
