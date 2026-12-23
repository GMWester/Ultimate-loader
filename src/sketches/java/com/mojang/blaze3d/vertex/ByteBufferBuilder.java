package com.mojang.blaze3d.vertex;

/** A sketch. */
public class ByteBufferBuilder implements AutoCloseable {
    public ByteBufferBuilder(int capacity) {}

    public native long reserve(int bytes);

    public native Result build();

    public native void clear();

    @Override
    public native void close();

    public static class Result {}
}
