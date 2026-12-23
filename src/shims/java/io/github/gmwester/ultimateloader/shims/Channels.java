package io.github.gmwester.ultimateloader.shims;

import io.netty.buffer.Unpooled;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;

/** Fabric's channels as they were until 1.20.4: a name, and bytes. Since 1.20.5 every channel needs a type that is known on both sides. */
public final class Channels {
    private static final Map<ResourceLocation, CustomPacketPayload.Type<RawPayload>> TYPES = new HashMap<>();

    private Channels() {}

    static synchronized CustomPacketPayload.Type<RawPayload> type(ResourceLocation channel) {
        CustomPacketPayload.Type<RawPayload> type = TYPES.get(channel);
        if (type == null) {
            type = new CustomPacketPayload.Type<>(channel);
            TYPES.put(channel, type);
            // In the old days nobody had to say which way a channel goes.
            register("playC2S", "serverboundPlay", type);
            register("playS2C", "clientboundPlay", type);
        }
        return type;
    }

    @SuppressWarnings("unchecked")
    private static void register(String name, String newName, CustomPacketPayload.Type<RawPayload> type) {
        try {
            Method registry;
            try {
                registry = PayloadTypeRegistry.class.getMethod(name);
            } catch (NoSuchMethodException e) {
                registry = PayloadTypeRegistry.class.getMethod(newName);
            }
            ((PayloadTypeRegistry<RegistryFriendlyByteBuf>) registry.invoke(null)).register(type, new RawCodec(type));
        } catch (IllegalArgumentException e) {
            // Another part of the mod has done it already.
        } catch (ReflectiveOperationException | RuntimeException e) {
            System.out.println("[Ultimate Loader] A channel could not be opened: " + type + ", " + e);
        }
    }

    static RawPayload payload(ResourceLocation channel, FriendlyByteBuf data) {
        return new RawPayload(type(channel), data);
    }

    static RawPayload payload(FabricPacket packet) {
        FriendlyByteBuf data = new FriendlyByteBuf(Unpooled.buffer(64));
        packet.write(data);
        return payload(packet.getType().getId(), data);
    }

    private static MinecraftServer server(ServerPlayer player) {
        return ((Entity) player).level().getServer();
    }

    private static ServerPlayNetworking.PlayPayloadHandler<RawPayload> handler(ServerHandler handler) {
        return (payload, context) -> handler.receive(server(context.player()), context.player(), context.player().connection, payload.read(), context.responseSender());
    }

    private static <T extends FabricPacket> ServerPlayNetworking.PlayPayloadHandler<RawPayload> handler(PacketType<T> type, ServerPacketHandler<T> handler) {
        return (payload, context) -> handler.receive(type.read(payload.read()), context.player(), context.responseSender());
    }

    public static boolean receive(ResourceLocation channel, ServerHandler handler) {
        return ServerPlayNetworking.registerGlobalReceiver(type(channel), handler(handler));
    }

    public static boolean receive(ServerGamePacketListenerImpl connection, ResourceLocation channel, ServerHandler handler) {
        return ServerPlayNetworking.registerReceiver(connection, type(channel), handler(handler));
    }

    public static <T extends FabricPacket> boolean receive(PacketType<T> type, ServerPacketHandler<T> handler) {
        return ServerPlayNetworking.registerGlobalReceiver(type(type.getId()), handler(type, handler));
    }

    public static <T extends FabricPacket> boolean receive(ServerGamePacketListenerImpl connection, PacketType<T> type, ServerPacketHandler<T> handler) {
        return ServerPlayNetworking.registerReceiver(connection, type(type.getId()), handler(type, handler));
    }

    public static void send(ServerPlayer player, ResourceLocation channel, FriendlyByteBuf data) {
        ServerPlayNetworking.send(player, payload(channel, data));
    }

    public static void send(ServerPlayer player, FabricPacket packet) {
        ServerPlayNetworking.send(player, payload(packet));
    }

    public static boolean canSend(ServerPlayer player, PacketType<?> type) {
        return ServerPlayNetworking.canSend(player, type(type.getId()));
    }

    public static boolean canSend(ServerGamePacketListenerImpl connection, PacketType<?> type) {
        return ServerPlayNetworking.canSend(connection, type(type.getId()));
    }

    public static Packet<?> packet(ResourceLocation channel, FriendlyByteBuf data) {
        return new ClientboundCustomPayloadPacket(payload(channel, data));
    }

    public static void reply(PacketSender sender, ResourceLocation channel, FriendlyByteBuf data) {
        sender.sendPacket(payload(channel, data));
    }

    public static void reply(PacketSender sender, FabricPacket packet) {
        sender.sendPacket(payload(packet));
    }
}
