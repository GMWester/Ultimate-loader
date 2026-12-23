package io.netty.buffer;

/** A sketch. */
public abstract class ByteBuf {
    public native int readableBytes();

    public native int readInt();

    public native ByteBuf writeInt(int value);

    public native ByteBuf copy();

    public native ByteBuf slice();

    public native ByteBuf writeBytes(ByteBuf from);

    public native ByteBuf writeBytes(ByteBuf from, int length);
}
