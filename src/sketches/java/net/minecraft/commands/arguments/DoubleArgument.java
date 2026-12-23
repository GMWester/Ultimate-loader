package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

/** A sketch. */
public class DoubleArgument {
    public static native ArgumentType<Double> doubleArg(double min, double max);
}
