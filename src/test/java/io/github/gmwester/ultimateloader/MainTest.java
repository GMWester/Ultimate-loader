package io.github.gmwester.ultimateloader;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.util.Json;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainTest {
    @TempDir Path game;
    private String output;

    private int run(String... args) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int code = Main.run(args, new PrintStream(out, true, "UTF-8"));
        output = out.toString("UTF-8");
        return code;
    }

    private static String fabric(String id, String version) {
        return "{\"id\":\"" + id + "\",\"version\":\"1\",\"depends\":{\"minecraft\":\"" + version + "\"}}";
    }

    @Test
    void scanForecastsWithoutTouchingAnything() throws IOException {
        Jars.write(game.resolve("mods/a.jar"), "fabric.mod.json", fabric("a", "1.21.1"));
        Jars.write(game.resolve("mods/b.jar"), "fabric.mod.json", fabric("b", "1.16.5"));
        Jars.write(game.resolve("mods/c.jar"), "riftmod.json", "{\"id\":\"c\"}");
        assertEquals(0, run("scan", "--game-dir", game.toString(), "--game", "1.21.1", "--loader", "fabric", "--loader-version", "0.16.10", "--json"));
        Map<String, Object> report = Json.parseObject(output);
        assertEquals(Boolean.TRUE, report.get("forecast"));
        StringBuilder text = new StringBuilder();
        for (Object mod : (List<?>) report.get("mods")) text.append(((Map<?, ?>) mod).get("file")).append(' ').append(((Map<?, ?>) mod).get("status")).append(' ');
        assertEquals("a.jar native b.jar translated c.jar skipped ", text.toString());
        assertFalse(Files.exists(game.resolve(".ultimate-loader")));
        assertFalse(Files.exists(game.resolve("ultimate-loader")));
    }

    @Test
    void scanCanBeReadByPeople() throws IOException {
        Jars.write(game.resolve("mods/a.jar"), "fabric.mod.json", fabric("a", "1.21.1"));
        assertEquals(0, run("scan", "--game-dir", game.toString(), "--game", "1.21.1", "--loader", "fabric"));
        assertTrue(output.contains("Runs as is: 1"), output);
    }

    @Test
    void wrongUseIsExplained() throws IOException {
        assertEquals(2, run("scan", "--game", "1.21.1"));
        assertTrue(output.contains("--game-dir"), output);
        assertEquals(2, run("scan", "--game-dir", game.toString(), "--game", "what", "--loader", "fabric"));
        assertTrue(output.contains("what"), output);
        assertEquals(2, run("dance"));
        assertTrue(output.contains("scan"), output);
        assertEquals(0, run());
        assertTrue(output.contains("-javaagent"), output);
    }
}
