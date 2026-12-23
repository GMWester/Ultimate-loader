package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

/** A sketch. */
public class IntegerArgument {
    public static native ArgumentType<Integer> integer(int min, int max);
}
