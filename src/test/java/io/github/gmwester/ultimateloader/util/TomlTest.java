package io.github.gmwester.ultimateloader.util;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TomlTest {
    @Test
    void readsAForgeModFile() {
        Map<String, Object> t = Toml.parse(String.join("\n",
                "modLoader=\"javafml\" # comment",
                "loaderVersion='[47,)'",
                "[[mods]]",
                "modId=\"demo\"",
                "description='''",
                "First line.",
                "It's \"quoted\".'''",
                "[[dependencies.demo]]",
                "    modId=\"minecraft\"",
                "    mandatory=true",
                "    versionRange=\"[1.20.1,1.21)\"",
                "[[dependencies.demo]]",
                "    modId = \"forge\"",
                "[modproperties.demo]",
                "a.b = [ 1, 2.5, \"x\", ] ",
                "inline = { file = \"m.json\", on = false }"));
        assertEquals("[47,)", t.get("loaderVersion"));
        Map<?, ?> mod = (Map<?, ?>) ((List<?>) t.get("mods")).get(0);
        assertEquals("First line.\nIt's \"quoted\".", mod.get("description"));
        List<?> depends = (List<?>) ((Map<?, ?>) t.get("dependencies")).get("demo");
        assertEquals(2, depends.size());
        assertEquals(Boolean.TRUE, ((Map<?, ?>) depends.get(0)).get("mandatory"));
        Map<?, ?> props = (Map<?, ?>) ((Map<?, ?>) t.get("modproperties")).get("demo");
        assertEquals("[1, 2.5, x]", ((Map<?, ?>) props.get("a")).get("b").toString());
        assertEquals("m.json", ((Map<?, ?>) props.get("inline")).get("file"));
    }

    @Test
    void readsQuotedKeysAndEscapes() {
        Map<String, Object> t = Toml.parse("\"a.b\" = \"tab\\there \\u00e9\"\nmulti = \"\"\"\none \\\n   two\"\"\"\n");
        assertEquals("tab\there \u00e9", t.get("a.b"));
        assertEquals("one two", t.get("multi"));
    }

    @Test
    void saysWhereAFileIsBroken() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Toml.parse("a = 1\nb = \"open\n"));
        assertTrue(e.getMessage().contains("line 2"), e.getMessage());
    }
}
