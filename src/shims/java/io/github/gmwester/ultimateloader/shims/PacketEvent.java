package io.github.gmwester.ultimateloader.shims;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;

/** A packet that has come in on an {@link EventChannel}, as Forge showed it to mods. */
public class PacketEvent {
    private final FriendlyByteBuf payload;
    private final Supplier<NetworkContext> source;

    PacketEvent(FriendlyByteBuf payload, Supplier<NetworkContext> source) {
        this.payload = payload;
        this.source = source;
    }

    public FriendlyByteBuf getPayload() {
        return payload;
    }

    public Supplier<NetworkContext> getSource() {
        return source;
    }

    public int getLoginIndex() {
        return Integer.MIN_VALUE;
    }

    /** What the server gets. */
    public static final class FromClient extends PacketEvent {
        FromClient(FriendlyByteBuf payload, Supplier<NetworkContext> source) {
            super(payload, source);
        }
    }

    /** What the client gets. */
    public static final class FromServer extends PacketEvent {
        FromServer(FriendlyByteBuf payload, Supplier<NetworkContext> source) {
            super(payload, source);
        }
    }
}
