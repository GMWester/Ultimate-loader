package net.minecraft.network.codec;

/** A sketch. */
public interface StreamDecoder<I, T> {
    T decode(I buffer);
}
