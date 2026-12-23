package io.github.gmwester.ultimateloader.shims;

import java.util.concurrent.CompletableFuture;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** What Forge told a mod about a packet that has come in. */
public final class NetworkContext {
    private final IPayloadContext context;
    private boolean handled;

    NetworkContext(IPayloadContext context) {
        this.context = context;
    }

    void reply(RawPayload payload) {
        context.reply(payload);
    }

    public NetworkDirection getDirection() {
        return context.flow() == PacketFlow.SERVERBOUND ? NetworkDirection.PLAY_TO_SERVER : NetworkDirection.PLAY_TO_CLIENT;
    }

    public void setPacketHandled(boolean handled) {
        this.handled = handled;
    }

    public boolean getPacketHandled() {
        return handled;
    }

    public CompletableFuture<Void> enqueueWork(Runnable work) {
        return context.enqueueWork(work);
    }

    /** Null on the client, where packets come from the server. */
    public ServerPlayer getSender() {
        return getDirection() == NetworkDirection.PLAY_TO_SERVER && context.player() instanceof ServerPlayer ? (ServerPlayer) context.player() : null;
    }

    public Connection getNetworkManager() {
        return context.connection();
    }
}
