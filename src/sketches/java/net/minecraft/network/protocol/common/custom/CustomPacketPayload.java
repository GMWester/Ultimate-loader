package net.minecraft.network.protocol.common.custom;

import net.minecraft.resources.ResourceLocation;

/** A sketch. */
public interface CustomPacketPayload {
    Type<? extends CustomPacketPayload> type();

    class Type<T extends CustomPacketPayload> {
        public Type(ResourceLocation id) {}
    }

    class TypeAndCodec<B, T extends CustomPacketPayload> {}
}
