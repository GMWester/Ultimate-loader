package com.mojang.brigadier.arguments;

/** A sketch. */
public class DoubleArgumentType implements ArgumentType<Double> {
    public native double getMinimum();

    public native double getMaximum();
}
