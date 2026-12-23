package com.mojang.serialization;

/** A sketch. */
public interface Decoder<A> {
    <T> DataResult<A> parse(DynamicOps<T> ops, T input);
}
