package com.mojang.serialization;

import java.util.function.Function;

/** A sketch. */
public interface Codec<A> extends Encoder<A>, Decoder<A> {
    <S> Codec<S> xmap(Function<? super A, ? extends S> to, Function<? super S, ? extends A> from);
}
