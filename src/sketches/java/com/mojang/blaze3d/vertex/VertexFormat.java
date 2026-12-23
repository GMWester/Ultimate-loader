package com.mojang.blaze3d.vertex;

/** A sketch. */
public class VertexFormat {
    public static native Builder builder();

    public native int getVertexSize();

    public enum Mode { QUADS }

    public enum IndexType { SHORT }

    public static class Builder {
        public native Builder add(String name, VertexFormatElement element);

        public native Builder padding(int bytes);

        public native VertexFormat build();
    }
}
