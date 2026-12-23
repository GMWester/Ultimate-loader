package io.github.gmwester.ultimateloader.shims;

import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.server.level.ServerPlayer;

/** What a mod does with a {@link FabricPacket} from a player. */
public interface ServerPacketHandler<T extends FabricPacket> {
    void receive(T packet, ServerPlayer player, PacketSender sender);
}
