package io.github.gmwester.ultimateloader.shims;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.LongArgument;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.AskServer;
import net.minecraft.commands.suggestions.CustomSuggestion;

/**
 * Since 26.4 the game tells players what a command takes, in a few kinds it can describe. For what older mods have this gives the
 * closest of them. The server goes on using the real ones. The agent copies these methods into the game's own classes.
 */
public final class CommandParts {
    private CommandParts() {}

    static SerializableArgument.BrigadierWrapper<?> argument(ArgumentType<?> type) {
        ArgumentType<?> known;
        if (type instanceof IntegerArgumentType) {
            known = IntegerArgument.integer(((IntegerArgumentType) type).getMinimum(), ((IntegerArgumentType) type).getMaximum());
        } else if (type instanceof LongArgumentType) {
            known = LongArgument.longArg(((LongArgumentType) type).getMinimum(), ((LongArgumentType) type).getMaximum());
        } else if (type instanceof FloatArgumentType) {
            known = FloatArgument.floatArg(((FloatArgumentType) type).getMinimum(), ((FloatArgumentType) type).getMaximum());
        } else if (type instanceof DoubleArgumentType) {
            known = DoubleArgument.doubleArg(((DoubleArgumentType) type).getMinimum(), ((DoubleArgumentType) type).getMaximum());
        } else if (type instanceof BoolArgumentType) {
            known = BooleanArgument.bool();
        } else if (type instanceof StringArgumentType && type.toString().equals("word()")) {
            known = StringArgument.word();
        } else if (type instanceof StringArgumentType && type.toString().equals("greedyString()")) {
            known = StringArgument.greedyString();
        } else {
            known = StringArgument.string();
        }
        return (SerializableArgument.BrigadierWrapper<?>) known;
    }

    static CustomSuggestion.BrigadierWrapper<?> suggestion(SuggestionProvider<?> provider) {
        return new CustomSuggestion.BrigadierWrapper<Object>(AskServer.INSTANCE);
    }
}
