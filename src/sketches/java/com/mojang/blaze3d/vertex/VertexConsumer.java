package com.mojang.blaze3d.vertex;

import net.minecraft.client.renderer.block.model.BakedQuad;

/** A sketch. */
public interface VertexConsumer {
    VertexConsumer addVertex(float x, float y, float z);

    VertexConsumer setColor(int red, int green, int blue, int alpha);

    VertexConsumer setColor(int color);

    VertexConsumer setUv(float u, float v);

    VertexConsumer setUv1(int u, int v);

    VertexConsumer setOverlay(int overlay);

    VertexConsumer setUv2(int u, int v);

    VertexConsumer setLight(int light);

    VertexConsumer setNormal(float x, float y, float z);

    void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float normalX, float normalY, float normalZ);

    default void putBulkData(PoseStack.Pose pose, BakedQuad quad, float red, float green, float blue, float alpha, int light, int overlay) {}

    default void putBulkData(PoseStack.Pose pose, BakedQuad quad, float[] brightness, float red, float green, float blue, float alpha, int[] light, int overlay, boolean colorize) {}
}
