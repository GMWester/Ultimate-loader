package net.minecraft.client.renderer;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;

/** A sketch. */
public interface MultiBufferSource {
    static BufferSource immediate(ByteBufferBuilder buffer) {
        return null;
    }

    class BufferSource {}
}
