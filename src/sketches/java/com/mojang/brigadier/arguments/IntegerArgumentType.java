package com.mojang.brigadier.arguments;

/** A sketch. */
public class IntegerArgumentType implements ArgumentType<Integer> {
    public native int getMinimum();

    public native int getMaximum();
}
