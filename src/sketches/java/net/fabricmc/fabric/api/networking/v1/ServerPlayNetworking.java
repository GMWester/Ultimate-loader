package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/** A sketch. */
public final class ServerPlayNetworking {
    public static native <T extends CustomPacketPayload> boolean registerGlobalReceiver(CustomPacketPayload.Type<T> type, PlayPayloadHandler<T> handler);

    public static native <T extends CustomPacketPayload> boolean registerReceiver(ServerGamePacketListenerImpl connection, CustomPacketPayload.Type<T> type, PlayPayloadHandler<T> handler);

    public static native void send(ServerPlayer player, CustomPacketPayload payload);

    public static native boolean canSend(ServerPlayer player, CustomPacketPayload.Type<?> type);

    public static native boolean canSend(ServerGamePacketListenerImpl connection, CustomPacketPayload.Type<?> type);

    public interface PlayPayloadHandler<T extends CustomPacketPayload> {
        void receive(T payload, Context context);
    }

    public interface Context {
        ServerPlayer player();

        PacketSender responseSender();
    }
}
