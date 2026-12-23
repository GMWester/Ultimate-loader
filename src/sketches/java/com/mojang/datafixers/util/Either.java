package com.mojang.datafixers.util;

/** A sketch. */
public abstract class Either<L, R> {
    public static <L, R> Either<L, R> left(L value) { throw new AssertionError(); }

    public static <L, R> Either<L, R> right(R value) { throw new AssertionError(); }
}
