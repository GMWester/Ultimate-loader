package com.mojang.serialization;

import com.mojang.datafixers.util.Either;
import java.util.Optional;
import java.util.function.Function;

/** A sketch. */
public interface DataResult<R> {
    Optional<R> result();

    Optional<Error<R>> error();

    /** A sketch. */
    final class Error<R> { }
}
