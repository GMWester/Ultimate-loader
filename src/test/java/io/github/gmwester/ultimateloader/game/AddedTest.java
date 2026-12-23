package io.github.gmwester.ultimateloader.game;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AddedTest {
    @TempDir Path folder;

    private static final String[] CLASSES = {
            "package org.spongepowered.asm.mixin; public @interface Mixin { Class<?>[] value() default {}; String[] targets() default {}; }",
            "package g; public class Pos { }", "package g; public class World { }",
            "package mod; public interface Extra { default int extra() { return 5; } }",
            "package mod.mixin; @org.spongepowered.asm.mixin.Mixin({g.Pos.class, g.World.class}) public class A implements mod.Extra, Runnable { public void run() { } }",
            "package mod.mixin; @org.spongepowered.asm.mixin.Mixin(targets = \"g.Hidden$Part\") public class B implements mod.Extra { }",
            "package mod.mixin; @org.spongepowered.asm.mixin.Mixin(g.Pos.class) public class Unlisted implements Comparable<String> { public int compareTo(String s) { return 0; } }"};

    private static byte[] jar(Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    @Test
    void readsWhatMixinsGiveToClassesInAModAndTheModsInsideIt() throws IOException {
        Map<String, byte[]> inner = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> c : Sources.compile(CLASSES).entrySet()) {
            if (c.getKey().startsWith("mod/")) inner.put(c.getKey() + ".class", c.getValue());
        }
        inner.put("mod.mixins.json", "{\"package\": \"mod.mixin\", \"mixins\": [\"A\"], \"client\": [\"B\", \"Missing\"]}".getBytes(StandardCharsets.UTF_8));
        inner.put("other.json", "[not json".getBytes(StandardCharsets.UTF_8));
        Map<String, byte[]> outer = new LinkedHashMap<>();
        outer.put("META-INF/jars/inner.jar", jar(inner));
        Path file = Files.write(folder.resolve("mod.jar"), jar(outer));

        Added added = Added.by(Collections.singletonList(file), true);
        assertEquals("{g/Hidden$Part=[mod/Extra], g/Pos=[java/lang/Runnable, mod/Extra], g/World=[java/lang/Runnable, mod/Extra]}", added.interfaces().toString());
        assertEquals("{g2/Pos=[java/lang/Runnable, mod/Extra]}", added.under(name -> name.equals("g/Pos") ? "g2/Pos" : name.startsWith("g/") ? null : name).interfaces().toString());
        assertTrue(Added.by(Collections.singletonList(file), false).interfaces().isEmpty());
        assertTrue(Added.by(Collections.singletonList(folder.resolve("nothing.jar")), true).interfaces().isEmpty());
    }

    @Test
    void anIndexFindsWhatWasAdded() throws IOException {
        Map<String, byte[]> classes = Sources.compile(CLASSES);
        GameIndex index = new GameIndex(new ClassSource() {
            @Override
            public byte[] find(String name) {
                return classes.get(name);
            }

            @Override
            public java.util.Set<String> names() {
                return classes.keySet();
            }
        });
        assertNull(index.method("g/Pos", "extra", "()I"));
        Added added = new Added();
        added.give("g/Pos", "mod/Extra");
        added.give("g/World", "else/Where");
        index.with(added);
        assertEquals("mod/Extra", index.method("g/Pos", "extra", "()I").owner.name);
        assertTrue(index.isKind("g/Pos", "mod/Extra"));
        assertTrue(index.isComplete("g/Pos"));
        assertFalse(index.isComplete("g/World")); // nobody knows what else/Where has
        assertEquals("mod/Extra", new GameIndex(index.asSource()).method("g/Pos", "extra", "()I").owner.name);
    }
}
