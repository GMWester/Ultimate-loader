package io.github.gmwester.ultimateloader.agent;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.link.Universe;
import io.github.gmwester.ultimateloader.link.UniverseTest;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MadeForTest {
    @TempDir Path dir;

    private String find(String description, String text, String game, String use, String planned) throws Exception {
        Universe universe = UniverseTest.fourVersions(dir.resolve("universe"));
        Path jar = Jars.write(dir.resolve("thing-1.0.jar"), description, text, "m/M.class", Sources.compile(Sources.compile(game), "package m; class M { " + use + " }").get("m/M"));
        ModFile file = ModReader.read(jar);
        return String.valueOf(new MadeFor(universe).find(file, file.identities().get(0), McVersion.parse(planned), null));
    }

    private static String toml(String range) {
        return "modLoader=\"javafml\"\n[[mods]]\nmodId=\"m\"\n[[dependencies.m]]\nmodId=\"minecraft\"\nmandatory=true\nversionRange=\"" + range + "\"\n";
    }

    @Test
    void forgesNamesTellTheErasApart() throws Exception {
        String hidden = "package net.minecraft.world; public class Level { public void m_1_(int i, long l) {} }";
        String real = "package net.minecraft.world; public class Level { public void set(int i, long l) {} }";
        // It says "from 1.20.1 on", and in 1.21.11 Forge has real names. This one uses the hidden ones.
        assertEquals("1.20.1", find("META-INF/mods.toml", toml("[1.20.1,)"), hidden, "void a(net.minecraft.world.Level l) { l.m_1_(1, 2); }", "1.21.11"));
        assertEquals("1.21.11", find("META-INF/mods.toml", toml("[1.20.1,)"), real, "void a(net.minecraft.world.Level l) { l.set(1, 2); }", "1.21.11"));
        assertEquals("1.16.5", find("META-INF/mods.toml", toml("[1.16.5,)"), "package net.minecraft.world; public class World { public void func_1_a(int i) {} }",
                "void a(net.minecraft.world.World l) { l.func_1_a(1); }", "1.21.11"));
    }

    @Test
    void whatUsesNothingOfTheGameGivesNoClue() throws Exception {
        assertEquals("1.21.11", find("META-INF/mods.toml", toml("[1.20.1,)"), "package x; class X { }", "", "1.21.11"));
    }

    @Test
    void aModThatDoesNotSayWhatItIsForIsLookedAt() throws Exception {
        String plain = "modLoader=\"javafml\"\n[[mods]]\nmodId=\"m\"\n";
        assertEquals("1.20.1", find("META-INF/mods.toml", plain, "package net.minecraft.world; public class Level { public void m_1_(int i, long l) {} }",
                "void a(net.minecraft.world.Level l) { l.m_1_(1, 2); }", "26.1"));
        assertEquals("1.21.11", find("META-INF/mods.toml", plain, "package net.minecraft.world; public class Level { public void set(int i, long l) {} }",
                "void a(net.minecraft.world.Level l) { l.set(1, 2); }", "26.1"));
    }
}
