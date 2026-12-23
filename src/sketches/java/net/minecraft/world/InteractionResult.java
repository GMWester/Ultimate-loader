package net.minecraft.world;

/** A sketch, as it is since 1.21.2. */
public interface InteractionResult {
    Success SUCCESS = null;
    Success CONSUME = null;
    Fail FAIL = null;
    Pass PASS = null;

    /** A sketch. */
    final class Success implements InteractionResult { }

    /** A sketch. */
    final class Fail implements InteractionResult { }

    /** A sketch. */
    final class Pass implements InteractionResult { }
}
