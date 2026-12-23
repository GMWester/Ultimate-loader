package com.mojang.blaze3d.vertex;

/** A sketch. */
public class MeshData implements AutoCloseable {
    public MeshData(ByteBufferBuilder.Result vertexBuffer, DrawState drawState) {}

    public native DrawState drawState();

    @Override
    public native void close();

    public static class DrawState {
        public DrawState(VertexFormat format, int vertexCount, int indexCount, VertexFormat.Mode mode, VertexFormat.IndexType indexType) {}

        public native int vertexCount();
    }
}
