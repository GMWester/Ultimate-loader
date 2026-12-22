package io.github.gmwester.ultimateloader.util;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonTest {
    @Test
    void readsEveryKindOfValue() {
        Map<?, ?> o = (Map<?, ?>) Json.parse("{\"a\":[1,-2.5,true,null],\"b\":{\"c\":\"x\\n\\u00e9\"}}");
        assertEquals("[1, -2.5, true, null]", o.get("a").toString());
        assertEquals("x\n\u00e9", ((Map<?, ?>) o.get("b")).get("c"));
    }

    @Test
    void acceptsTheSloppyFilesModsReallyShip() {
        String text = "\ufeff// comment\n{ \"a\": \"line\nbreak\", /* more */ \"b\": [1, 2,], }";
        Map<?, ?> o = (Map<?, ?>) Json.parse(text);
        assertEquals("line\nbreak", o.get("a"));
        assertEquals(2, ((List<?>) o.get("b")).size());
    }

    @Test
    void saysWhereAFileIsBroken() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Json.parse("{\"a\":\n  oops}"));
        assertTrue(e.getMessage().contains("line 2"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{\"a\":1"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse(""));
    }

    @Test
    void deepNestingIsRefusedInsteadOfCrashing() {
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 200_000; i++) deep.append('[');
        assertThrows(IllegalArgumentException.class, () -> Json.parse(deep.toString()));
    }

    @Test
    void writesWhatItCanReadBack() {
        String text = "{\"a\": [1, \"q\\\"uo\\\\te\\n\", false, null], \"b\": {}, \"c\": []}";
        Object value = Json.parse(text);
        assertEquals(value, Json.parse(Json.write(value)));
    }
}
