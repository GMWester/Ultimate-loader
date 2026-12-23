package io.github.gmwester.ultimateloader.shims;

import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;

/** What a mod does with a {@link FabricPacket} from the server. */
public interface ClientPacketHandler<T extends FabricPacket> {
    void receive(T packet, LocalPlayer player, PacketSender sender);
}
