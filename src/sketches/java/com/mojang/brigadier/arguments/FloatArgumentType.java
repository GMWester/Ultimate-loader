package com.mojang.brigadier.arguments;

/** A sketch. */
public class FloatArgumentType implements ArgumentType<Float> {
    public native float getMinimum();

    public native float getMaximum();
}
