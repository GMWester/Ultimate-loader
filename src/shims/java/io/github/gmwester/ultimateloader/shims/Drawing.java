package io.github.gmwester.ultimateloader.shims;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.Map;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/** Drawing the way it was done until 1.20.6. */
public final class Drawing {
    private static ReusableBuilder shared;

    private Drawing() {}

    public static BufferBuilder builder(int capacity) {
        return new ReusableBuilder(new ByteBufferBuilder(Math.max(256, Math.min(capacity, 1 << 18)) * 6));
    }

    /** Everyone who draws at once shares this one. */
    public static BufferBuilder builder(Tesselator tesselator) {
        if (shared == null) shared = new ReusableBuilder(new ByteBufferBuilder(1536));
        return shared;
    }

    public static void begin(BufferBuilder builder, VertexFormat.Mode mode, VertexFormat format) {
        if (builder instanceof ReusableBuilder) ((ReusableBuilder) builder).begin(mode, format);
    }

    public static MeshData end(BufferBuilder builder) {
        MeshData mesh = builder.buildOrThrow();
        if (builder instanceof ReusableBuilder) ((ReusableBuilder) builder).finished = mesh;
        return mesh;
    }

    public static MeshData endUnlessEmpty(BufferBuilder builder) {
        return builder.build();
    }

    public static boolean isBuilding(BufferBuilder builder) {
        return !(builder instanceof ReusableBuilder) || ((ReusableBuilder) builder).isBuilding();
    }

    public static boolean isEmpty(BufferBuilder builder) {
        return builder instanceof ReusableBuilder && ((ReusableBuilder) builder).isEmpty();
    }

    public static boolean isEmpty(MeshData mesh) {
        return mesh.drawState().vertexCount() == 0;
    }

    public static void discard(BufferBuilder builder) {
        if (builder instanceof ReusableBuilder) ((ReusableBuilder) builder).discard();
    }

    public static void draw(Tesselator tesselator) {
        BufferUploader.drawWithShader(end(builder(tesselator)));
    }

    /** Until 1.18.2 a drawing was ended first, and then its builder was handed over. */
    public static void draw(BufferBuilder builder) {
        if (!(builder instanceof ReusableBuilder)) return;
        MeshData mesh = ((ReusableBuilder) builder).finished;
        ((ReusableBuilder) builder).finished = null;
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }

    public static void draw(RenderType type, BufferBuilder builder, VertexSorting sorting) {
        MeshData mesh = builder.build();
        if (mesh != null) type.draw(mesh);
    }

    public static ByteBufferBuilder bytes(BufferBuilder builder) {
        return builder instanceof ReusableBuilder ? ((ReusableBuilder) builder).bytes : new ByteBufferBuilder(1536);
    }

    /** The buffers with a place of their own only save some work. Without them everything is drawn one after the other. */
    public static MultiBufferSource.BufferSource source(Map<RenderType, BufferBuilder> fixed, BufferBuilder rest) {
        return MultiBufferSource.immediate(bytes(rest));
    }

    public static VertexFormat format(ImmutableMap<String, VertexFormatElement> elements) {
        VertexFormat.Builder builder = VertexFormat.builder();
        for (Map.Entry<String, VertexFormatElement> entry : elements.entrySet()) {
            if (entry.getValue() == null) builder.padding(1);
            else builder.add(entry.getKey(), entry.getValue());
        }
        return builder.build();
    }

    public static int integers(VertexFormat format) {
        return format.getVertexSize() / 4;
    }

    // One corner.

    public static VertexConsumer normal(VertexConsumer to, Matrix3f matrix, float x, float y, float z) {
        Vector3f turned = matrix.transform(new Vector3f(x, y, z));
        return to.setNormal(turned.x, turned.y, turned.z);
    }

    public static void vertex(VertexConsumer to, float x, float y, float z, float red, float green, float blue, float alpha, float u, float v, int overlay, int light,
            float normalX, float normalY, float normalZ) {
        to.addVertex(x, y, z, part(alpha) << 24 | part(red) << 16 | part(green) << 8 | part(blue), u, v, overlay, light, normalX, normalY, normalZ);
    }

    private static int part(float color) {
        return (int) (color * 255) & 255;
    }

    public static void quad(VertexConsumer to, PoseStack.Pose pose, BakedQuad quad, float red, float green, float blue, int light, int overlay) {
        to.putBulkData(pose, quad, red, green, blue, 1, light, overlay);
    }

    public static void quad(VertexConsumer to, PoseStack.Pose pose, BakedQuad quad, float[] brightness, float red, float green, float blue, int[] light, int overlay, boolean colorize) {
        to.putBulkData(pose, quad, brightness, red, green, blue, 1, light, overlay, colorize);
    }
}
