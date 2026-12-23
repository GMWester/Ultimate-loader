package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

/** A sketch. */
public interface SerializableArgument<T> {
    interface BrigadierWrapper<T> extends ArgumentType<T> {}
}
