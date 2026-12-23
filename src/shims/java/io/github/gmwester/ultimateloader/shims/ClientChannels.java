package io.github.gmwester.ultimateloader.shims;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;

/** The side of {@link Channels} that only the client has. */
public final class ClientChannels {
    private ClientChannels() {}

    private static ClientPlayNetworking.PlayPayloadHandler<RawPayload> handler(ClientHandler handler) {
        return (payload, context) -> handler.receive(context.client(), context.client().getConnection(), payload.read(), context.responseSender());
    }

    private static <T extends FabricPacket> ClientPlayNetworking.PlayPayloadHandler<RawPayload> handler(PacketType<T> type, ClientPacketHandler<T> handler) {
        return (payload, context) -> handler.receive(type.read(payload.read()), context.player(), context.responseSender());
    }

    public static boolean receive(ResourceLocation channel, ClientHandler handler) {
        return ClientPlayNetworking.registerGlobalReceiver(Channels.type(channel), handler(handler));
    }

    public static boolean receiveNow(ResourceLocation channel, ClientHandler handler) {
        return ClientPlayNetworking.registerReceiver(Channels.type(channel), handler(handler));
    }

    public static <T extends FabricPacket> boolean receive(PacketType<T> type, ClientPacketHandler<T> handler) {
        return ClientPlayNetworking.registerGlobalReceiver(Channels.type(type.getId()), handler(type, handler));
    }

    public static <T extends FabricPacket> boolean receiveNow(PacketType<T> type, ClientPacketHandler<T> handler) {
        return ClientPlayNetworking.registerReceiver(Channels.type(type.getId()), handler(type, handler));
    }

    public static void send(ResourceLocation channel, FriendlyByteBuf data) {
        ClientPlayNetworking.send(Channels.payload(channel, data));
    }

    public static void send(FabricPacket packet) {
        ClientPlayNetworking.send(Channels.payload(packet));
    }

    public static boolean canSend(PacketType<?> type) {
        return ClientPlayNetworking.canSend(Channels.type(type.getId()));
    }

    public static Packet<?> packet(ResourceLocation channel, FriendlyByteBuf data) {
        return new ServerboundCustomPayloadPacket(Channels.payload(channel, data));
    }
}
