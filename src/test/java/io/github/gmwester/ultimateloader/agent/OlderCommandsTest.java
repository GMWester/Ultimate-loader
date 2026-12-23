package io.github.gmwester.ultimateloader.agent;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class OlderCommandsTest {
    private final Map<String, byte[]> classes = new TreeMap<>();
    private ClassLoader loader;

    private void game(String place, String... sources) {
        classes.putAll(Sources.compile(sources));
        assertNull(new OlderCommands().transform(null, "a/B", null, null, classes.get(place)));
        classes.put(place, new OlderCommands().transform(null, place, null, null, classes.get(place)));
        loader = Sources.loader(classes);
    }

    @Test
    void conditionsTheGameCannotDescribeAreShownToEveryone() throws Exception {
        game("net/minecraft/commands/CommandBox",
                "package net.minecraft.server.permissions; public class PermissionProviderCheck<T> implements java.util.function.Predicate<T> { public static final PermissionProviderCheck<?> ALWAYS_PASS = new PermissionProviderCheck<Object>();"
                        + " public boolean test(T t) { return true; } }",
                "package net.minecraft.commands; public class CommandBox { public static <T> java.util.function.Predicate<T> convertNodePermissionCheck(java.util.function.Predicate<T> p) {"
                        + " if (p instanceof net.minecraft.server.permissions.PermissionProviderCheck) return p; throw new UnsupportedOperationException(\"Unsupported predicate: \" + p); }"
                        + " public static void other() { throw new IllegalStateException(); } }");
        Method convert = loader.loadClass("net.minecraft.commands.CommandBox").getMethod("convertNodePermissionCheck", Predicate.class);
        Object all = loader.loadClass("net.minecraft.server.permissions.PermissionProviderCheck").getField("ALWAYS_PASS").get(null);
        assertSame(all, convert.invoke(null, (Predicate<Object>) x -> false));
        assertSame(all, convert.invoke(null, all));
        assertThrows(Exception.class, () -> loader.loadClass("net.minecraft.commands.CommandBox").getMethod("other").invoke(null));
    }

    @Test
    void argumentsAreDescribedAsTheClosestTheGameKnows() throws Exception {
        String wrapped = "implements net.minecraft.commands.arguments.SerializableArgument.BrigadierWrapper<Object> { final String s; Known(String s) { this.s = s; } public String toString() { return s; } ";
        StringBuilder known = new StringBuilder("package net.minecraft.commands.arguments; public class Known " + wrapped + "}");
        String type = "com.mojang.brigadier.arguments.ArgumentType";
        java.util.List<String> sources = new java.util.ArrayList<>(java.util.Arrays.asList(known.toString(),
                "package com.mojang.brigadier.arguments; public interface ArgumentType<T> { }",
                "package com.mojang.brigadier.arguments; public class StringArgumentType implements ArgumentType<String> { final String s; public StringArgumentType(String s) { this.s = s; } public String toString() { return s; } }",
                "package com.mojang.brigadier.arguments; public class BoolArgumentType implements ArgumentType<Boolean> { }",
                "package net.minecraft.commands.arguments; public interface SerializableArgument<T> { interface BrigadierWrapper<T> extends " + type + "<T> { }"
                        + " static <T> BrigadierWrapper<T> castOrThrow(" + type + "<T> t) { if (t instanceof BrigadierWrapper) return (BrigadierWrapper<T>) t; throw new UnsupportedOperationException(\"\" + t); } }",
                "package net.minecraft.commands.arguments; public class StringArgument { public static " + type + "<String> word() { return (" + type + ") new Known(\"word\"); } public static " + type
                        + "<String> string() { return (" + type + ") new Known(\"string\"); } public static " + type + "<String> greedyString() { return (" + type + ") new Known(\"greedy\"); } }",
                "package net.minecraft.commands.arguments; public class BooleanArgument { public static " + type + "<Boolean> bool() { return (" + type + ") new Known(\"bool\"); } }",
                "package mod; public class Own implements " + type + "<Object> { }"));
        for (String[] n : new String[][] {{"Integer", "int", "integer"}, {"Long", "long", "longArg"}, {"Float", "float", "floatArg"}, {"Double", "double", "doubleArg"}}) {
            sources.add("package com.mojang.brigadier.arguments; public class " + n[0] + "ArgumentType implements ArgumentType<" + n[0] + "> { public " + n[1] + " getMinimum() { return 3; } public " + n[1] + " getMaximum() { return 9; } }");
            sources.add("package net.minecraft.commands.arguments; public class " + n[0] + "Argument { public static " + type + "<" + n[0] + "> " + n[2] + "(" + n[1] + " a, " + n[1] + " b) { return (" + type
                    + ") new Known(\"" + n[1] + " \" + a + ' ' + b); } }");
        }
        game("net/minecraft/commands/arguments/SerializableArgument", sources.toArray(new String[0]));
        Class<?> argument = loader.loadClass(type);
        Method cast = loader.loadClass("net.minecraft.commands.arguments.SerializableArgument").getMethod("castOrThrow", argument);
        StringBuilder all = new StringBuilder();
        for (String kind : new String[] {"word()", "string()", "greedyString()"}) {
            all.append(cast.invoke(null, loader.loadClass("com.mojang.brigadier.arguments.StringArgumentType").getConstructor(String.class).newInstance(kind))).append(", ");
        }
        for (String name : new String[] {"com.mojang.brigadier.arguments.IntegerArgumentType", "com.mojang.brigadier.arguments.LongArgumentType", "com.mojang.brigadier.arguments.FloatArgumentType",
                "com.mojang.brigadier.arguments.DoubleArgumentType", "com.mojang.brigadier.arguments.BoolArgumentType", "mod.Own"}) {
            all.append(cast.invoke(null, loader.loadClass(name).getDeclaredConstructor().newInstance())).append(", ");
        }
        assertEquals("word, string, greedy, int 3 9, long 3 9, float 3.0 9.0, double 3.0 9.0, bool, string, ", all.toString());
    }

    @Test
    void suggestionsComeFromTheServer() throws Exception {
        game("net/minecraft/commands/suggestions/CustomSuggestion",
                "package com.mojang.brigadier.suggestion; public interface SuggestionProvider<S> { }",
                "package net.minecraft.commands.suggestions; public interface CustomSuggestion { final class BrigadierWrapper<T> implements com.mojang.brigadier.suggestion.SuggestionProvider<T> { public final CustomSuggestion of;"
                        + " public BrigadierWrapper(CustomSuggestion of) { this.of = of; } }"
                        + " static <T> BrigadierWrapper<T> castOrThrow(com.mojang.brigadier.suggestion.SuggestionProvider<T> p) { if (p instanceof BrigadierWrapper) return (BrigadierWrapper<T>) p; throw new UnsupportedOperationException(); } }",
                "package net.minecraft.commands.suggestions; public class AskServer implements CustomSuggestion { public static final AskServer INSTANCE = new AskServer(); public String toString() { return \"server\"; } }",
                "package mod; public class Own implements com.mojang.brigadier.suggestion.SuggestionProvider<Object> { }");
        Method cast = loader.loadClass("net.minecraft.commands.suggestions.CustomSuggestion").getMethod("castOrThrow", loader.loadClass("com.mojang.brigadier.suggestion.SuggestionProvider"));
        Object wrapper = cast.invoke(null, loader.loadClass("mod.Own").getDeclaredConstructor().newInstance());
        assertEquals("server", wrapper.getClass().getField("of").get(wrapper).toString());
    }
}
