package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

/** A sketch. */
public class FloatArgument {
    public static native ArgumentType<Float> floatArg(float min, float max);
}
