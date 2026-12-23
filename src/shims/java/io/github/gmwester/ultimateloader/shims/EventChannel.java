package io.github.gmwester.ultimateloader.shims;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Forge's channel that only hands out bytes, on top of NeoForge's payloads. */
public final class EventChannel {
    private final List<Consumer<PacketEvent>> onServer = new CopyOnWriteArrayList<>();
    private final List<Consumer<PacketEvent>> onClient = new CopyOnWriteArrayList<>();

    EventChannel(ResourceLocation name, String version) {
        CustomPacketPayload.Type<RawPayload> type = new CustomPacketPayload.Type<>(name);
        SimpleChannel.open(new PayloadRegistrar(version == null || version.isEmpty() ? "1" : version).optional().executesOn(HandlerThread.NETWORK), type, new RawCodec(type), this::receive);
    }

    private void receive(RawPayload payload, IPayloadContext context) {
        NetworkContext known = new NetworkContext(context);
        boolean server = known.getDirection() == NetworkDirection.PLAY_TO_SERVER;
        List<Consumer<PacketEvent>> listeners = server ? onServer : onClient;
        for (Consumer<PacketEvent> listener : listeners) {
            try {
                listener.accept(server ? new PacketEvent.FromClient(payload.read(), () -> known) : new PacketEvent.FromServer(payload.read(), () -> known));
            } catch (ClassCastException e) {
                // A listener for the other direction. Java does not say which kind one wants before it is tried.
                if (!String.valueOf(e.getMessage()).contains("PacketEvent$From")) throw e;
                listeners.remove(listener);
            }
        }
    }

    @SuppressWarnings("unchecked")
    public <T extends PacketEvent> void addListener(Consumer<T> listener) {
        onServer.add((Consumer<PacketEvent>) listener);
        onClient.add((Consumer<PacketEvent>) listener);
    }

    public boolean isRemotePresent(Connection connection) {
        return true;
    }
}
