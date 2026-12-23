package io.github.gmwester.ultimateloader.shims;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import java.util.Map;
import java.util.WeakHashMap;

/** From 1.19 to 1.20.6 ending a drawing gives it back. Before, it stayed with its builder until that was handed over. */
public final class Finished {
    private static final Map<BufferBuilder, BufferBuilder.RenderedBuffer> LAST = new WeakHashMap<>();

    private Finished() {}

    public static void end(BufferBuilder builder) {
        LAST.put(builder, builder.end());
    }

    public static void draw(BufferBuilder builder) {
        BufferBuilder.RenderedBuffer last = LAST.remove(builder);
        if (last != null) BufferUploader.drawWithShader(last);
    }
}
