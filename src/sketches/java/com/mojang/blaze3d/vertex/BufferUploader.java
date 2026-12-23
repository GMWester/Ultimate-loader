package com.mojang.blaze3d.vertex;

/** A sketch. */
public class BufferUploader {
    public static native void drawWithShader(MeshData mesh);

    public static native void drawWithShader(BufferBuilder.RenderedBuffer buffer);
}
