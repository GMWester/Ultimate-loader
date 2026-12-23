package io.github.gmwester.ultimateloader.agent;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class AnyConditionTest {
    @Test
    void conditionsTheGameCannotDescribeAreShownToEveryone() throws Exception {
        Map<String, byte[]> classes = new TreeMap<>(Sources.compile(
                "package net.minecraft.server.permissions; public class PermissionProviderCheck<T> implements java.util.function.Predicate<T> { public static final PermissionProviderCheck<?> ALWAYS_PASS = new PermissionProviderCheck<Object>();"
                        + " public boolean test(T t) { return true; } }",
                "package net.minecraft.commands; public class CommandBox { public static <T> java.util.function.Predicate<T> convertNodePermissionCheck(java.util.function.Predicate<T> p) {"
                        + " if (p instanceof net.minecraft.server.permissions.PermissionProviderCheck) return p; throw new UnsupportedOperationException(\"Unsupported predicate: \" + p); }"
                        + " public static void other() { throw new IllegalStateException(); } }"));
        String box = "net/minecraft/commands/CommandBox";
        assertNull(new AnyCondition().transform(null, "a/B", null, null, classes.get(box)));
        classes.put(box, new AnyCondition().transform(null, box, null, null, classes.get(box)));
        ClassLoader loader = Sources.loader(classes);
        Method convert = loader.loadClass("net.minecraft.commands.CommandBox").getMethod("convertNodePermissionCheck", Predicate.class);
        Object all = loader.loadClass("net.minecraft.server.permissions.PermissionProviderCheck").getField("ALWAYS_PASS").get(null);
        assertSame(all, convert.invoke(null, (Predicate<Object>) x -> false));
        assertSame(all, convert.invoke(null, all));
        assertThrows(Exception.class, () -> loader.loadClass("net.minecraft.commands.CommandBox").getMethod("other").invoke(null));
    }
}
