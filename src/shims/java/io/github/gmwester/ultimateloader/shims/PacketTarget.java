package io.github.gmwester.ultimateloader.shims;

import java.util.function.Consumer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** One choice out of {@link PacketTargets}. */
public final class PacketTarget {
    private final Consumer<CustomPacketPayload> sender;
    private final NetworkDirection direction;

    PacketTarget(Consumer<CustomPacketPayload> sender, NetworkDirection direction) {
        this.sender = sender;
        this.direction = direction;
    }

    void send(CustomPacketPayload payload) {
        sender.accept(payload);
    }

    public NetworkDirection getDirection() {
        return direction;
    }
}
