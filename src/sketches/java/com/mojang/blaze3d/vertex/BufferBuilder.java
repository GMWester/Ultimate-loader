package com.mojang.blaze3d.vertex;

/** A sketch. */
public class BufferBuilder implements VertexConsumer {
    public BufferBuilder(ByteBufferBuilder buffer, VertexFormat.Mode mode, VertexFormat format) {}

    public native MeshData build();

    public native MeshData buildOrThrow();

    @Override
    public native VertexConsumer addVertex(float x, float y, float z);

    @Override
    public native VertexConsumer setColor(int red, int green, int blue, int alpha);

    @Override
    public native VertexConsumer setColor(int color);

    @Override
    public native VertexConsumer setUv(float u, float v);

    @Override
    public native VertexConsumer setUv1(int u, int v);

    @Override
    public native VertexConsumer setOverlay(int overlay);

    @Override
    public native VertexConsumer setUv2(int u, int v);

    @Override
    public native VertexConsumer setLight(int light);

    @Override
    public native VertexConsumer setNormal(float x, float y, float z);

    @Override
    public native void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float normalX, float normalY, float normalZ);

    /** Until 1.20.6. */
    public native RenderedBuffer end();

    /** Until 1.20.6. */
    public static class RenderedBuffer {}
}
