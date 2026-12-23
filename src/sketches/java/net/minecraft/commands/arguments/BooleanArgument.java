package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

/** A sketch. */
public class BooleanArgument {
    public static native ArgumentType<Boolean> bool();
}
