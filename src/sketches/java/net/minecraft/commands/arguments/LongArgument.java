package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

/** A sketch. */
public class LongArgument {
    public static native ArgumentType<Long> longArg(long min, long max);
}
