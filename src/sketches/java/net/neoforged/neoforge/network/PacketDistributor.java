package net.neoforged.neoforge.network;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

/** A sketch. */
public final class PacketDistributor {
    public static native void sendToPlayer(ServerPlayer player, CustomPacketPayload payload, CustomPacketPayload... more);

    public static native void sendToPlayersInDimension(ServerLevel level, CustomPacketPayload payload, CustomPacketPayload... more);

    public static native void sendToPlayersNear(ServerLevel level, ServerPlayer excluded, double x, double y, double z, double radius, CustomPacketPayload payload, CustomPacketPayload... more);

    public static native void sendToAllPlayers(CustomPacketPayload payload, CustomPacketPayload... more);

    public static native void sendToPlayersTrackingEntity(Entity entity, CustomPacketPayload payload, CustomPacketPayload... more);

    public static native void sendToPlayersTrackingEntityAndSelf(Entity entity, CustomPacketPayload payload, CustomPacketPayload... more);

    public static native void sendToPlayersTrackingChunk(ServerLevel level, ChunkPos chunk, CustomPacketPayload payload, CustomPacketPayload... more);
}
