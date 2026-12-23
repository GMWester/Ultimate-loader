package net.neoforged.neoforge.network.handling;

import java.util.concurrent.CompletableFuture;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.entity.player.Player;

/** A sketch. */
public interface IPayloadContext {
    Connection connection();

    Player player();

    void reply(CustomPacketPayload payload);

    CompletableFuture<Void> enqueueWork(Runnable work);

    PacketFlow flow();
}
