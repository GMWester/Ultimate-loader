package io.github.gmwester.ultimateloader.link;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.game.ClassSource;
import io.github.gmwester.ultimateloader.game.GameIndex;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AcrossLoadersTest {
    private static AcrossLoaders between(Set<String> from, String... host) {
        Map<String, byte[]> classes = Sources.compile(host);
        return new AcrossLoaders(from, new GameIndex(new ClassSource() {
            @Override
            public byte[] find(String name) {
                return classes.get(name);
            }

            @Override
            public Set<String> names() {
                return classes.keySet();
            }
        }));
    }

    private static final String[] NEOFORGE = {"package net.neoforged.fml.common; public @interface Mod { }", "package net.neoforged.neoforge.common; public class Moved { }", "package net.minecraft; public class World { }"};

    @Test
    void whatWasRenamedIsFollowed() {
        AcrossLoaders names = between(new HashSet<>(Arrays.asList("net/minecraftforge/fml/common/Mod", "net/minecraftforge/other/Moved", "net/minecraftforge/Gone")), NEOFORGE);
        assertEquals("net/neoforged/fml/common/Mod", names.cls("net/minecraftforge/fml/common/Mod"));
        assertEquals("net/neoforged/neoforge/common/Moved", names.cls("net/minecraftforge/other/Moved"));
        assertNull(names.cls("net/minecraftforge/Gone"));
        assertEquals("net/minecraft/World", names.cls("net/minecraft/World"));
    }

    /** Some of a loader's own files may not have been had. What a mod asks of them can still have a place here. */
    @Test
    void partsNobodyCouldLookAtAreFollowedAsWell() {
        AcrossLoaders names = between(new HashSet<String>(), NEOFORGE);
        assertEquals("net/neoforged/fml/common/Mod", names.cls("net/minecraftforge/fml/common/Mod"));
        assertEquals("net/minecraftforge/Gone", names.cls("net/minecraftforge/Gone"), "nothing is known about it");
        assertEquals("mod/Moved", names.cls("mod/Moved"));
    }
}
