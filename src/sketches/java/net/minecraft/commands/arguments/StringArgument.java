package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

/** A sketch. */
public class StringArgument {
    public static native ArgumentType<String> word();

    public static native ArgumentType<String> string();

    public static native ArgumentType<String> greedyString();
}
