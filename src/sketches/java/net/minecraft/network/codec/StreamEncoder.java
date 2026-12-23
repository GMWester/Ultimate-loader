package net.minecraft.network.codec;

/** A sketch. */
public interface StreamEncoder<O, T> {
    void encode(O buffer, T value);
}
