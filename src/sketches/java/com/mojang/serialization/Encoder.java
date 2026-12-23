package com.mojang.serialization;

/** A sketch. */
public interface Encoder<A> {
    <T> DataResult<T> encodeStart(DynamicOps<T> ops, A input);
}
