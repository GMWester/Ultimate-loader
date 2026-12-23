package io.github.gmwester.ultimateloader.shims;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.DataResult;
import java.util.function.Consumer;

/** Mojang's library for reading data dropped some ways to get at a result with 1.20.5. */
public final class Results {
    private Results() {}

    public static <R> Either<R, Object> get(DataResult<R> result) {
        return result.result().isPresent() ? Either.left(result.result().get()) : Either.right(result.error().orElse(null));
    }

    public static <R> R getOrThrow(DataResult<R> result, boolean partial, Consumer<String> onError) {
        if (result.result().isPresent()) return result.result().get();
        String message = String.valueOf(result.error().orElse(null));
        onError.accept(message);
        throw new RuntimeException(message);
    }
}
