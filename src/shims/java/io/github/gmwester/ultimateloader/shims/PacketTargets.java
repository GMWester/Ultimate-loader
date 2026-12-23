package io.github.gmwester.ultimateloader.shims;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** Who a packet of a {@link SimpleChannel} goes to. */
public final class PacketTargets<T> {
    public static final PacketTargets<ServerPlayer> PLAYER = new PacketTargets<>((player, payload) -> PacketDistributor.sendToPlayer(player, payload));
    public static final PacketTargets<ResourceKey<Level>> DIMENSION = new PacketTargets<>((level, payload) -> PacketDistributor.sendToPlayersInDimension(level(level), payload));
    public static final PacketTargets<TargetPoint> NEAR = new PacketTargets<>((p, payload) -> PacketDistributor.sendToPlayersNear(level(p.level), p.excluded, p.x, p.y, p.z, p.radius, payload));
    public static final PacketTargets<Void> ALL = new PacketTargets<>((nothing, payload) -> PacketDistributor.sendToAllPlayers(payload));
    public static final PacketTargets<Void> SERVER = new PacketTargets<>((nothing, payload) -> ToServer.send(payload));
    public static final PacketTargets<Entity> TRACKING_ENTITY = new PacketTargets<>((entity, payload) -> PacketDistributor.sendToPlayersTrackingEntity(entity, payload));
    public static final PacketTargets<Entity> TRACKING_ENTITY_AND_SELF = new PacketTargets<>((entity, payload) -> PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, payload));
    public static final PacketTargets<LevelChunk> TRACKING_CHUNK = new PacketTargets<>((chunk, payload) -> PacketDistributor.sendToPlayersTrackingChunk((ServerLevel) chunk.getLevel(), ((ChunkAccess) chunk).getPos(), payload));
    public static final PacketTargets<List<Connection>> NMLIST = new PacketTargets<>((all, payload) -> {
        for (Connection one : all) one.send(new ClientboundCustomPayloadPacket(payload));
    });

    private final BiConsumer<T, CustomPacketPayload> sender;

    private PacketTargets(BiConsumer<T, CustomPacketPayload> sender) {
        this.sender = sender;
    }

    private static ServerLevel level(ResourceKey<Level> key) {
        return ServerLifecycleHooks.getCurrentServer().getLevel(key);
    }

    public PacketTarget with(Supplier<T> who) {
        return new PacketTarget(payload -> sender.accept(who.get(), payload), this == (Object) SERVER ? NetworkDirection.PLAY_TO_SERVER : NetworkDirection.PLAY_TO_CLIENT);
    }

    public PacketTarget noArg() {
        return with(() -> null);
    }
}
