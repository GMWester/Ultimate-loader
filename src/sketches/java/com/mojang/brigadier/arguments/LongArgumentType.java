package com.mojang.brigadier.arguments;

/** A sketch. */
public class LongArgumentType implements ArgumentType<Long> {
    public native long getMinimum();

    public native long getMaximum();
}
