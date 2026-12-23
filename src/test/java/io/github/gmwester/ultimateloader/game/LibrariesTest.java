package io.github.gmwester.ultimateloader.game;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.Sources;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibrariesTest {
    @TempDir Path dir;

    @Test
    void theGamesClassesHaveTheNamesThatWereAskedFor() throws Exception {
        JarSet jar = new JarSet(Jars.write(dir.resolve("api.jar"), Sources.entries(Sources.compile(
                "package net.minecraft; public class class_1 { }", "package api; public class Hook extends net.minecraft.class_1 { public net.minecraft.class_1[] last; public long on(int n, net.minecraft.class_1 c, String s) { return n; } }"))));
        Libraries libraries = new Libraries(jar, name -> name.equals("net/minecraft/class_1") ? "net/minecraft/World" : name);
        ClassInfo hook = libraries.outline("api/Hook");
        assertEquals("net/minecraft/World", hook.superName);
        assertEquals("[Lnet/minecraft/World;", hook.fields.get("last").desc);
        assertTrue(hook.methods.containsKey("on(ILnet/minecraft/World;Ljava/lang/String;)J"), hook.methods.keySet().toString());
        assertNull(libraries.outline("net/minecraft/class_1"));
    }
}
