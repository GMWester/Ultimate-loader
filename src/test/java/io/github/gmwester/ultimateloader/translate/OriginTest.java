package io.github.gmwester.ultimateloader.translate;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.HashSet;
import org.junit.jupiter.api.Test;

class OriginTest {
    @Test
    void aFileNameOrVersionOftenSaysIt() {
        assertEquals("[1.20.1]", Origin.hints("appleskin-fabric-mc1.20.1-2.5.2.jar", "2.5.2+mc1.20.1").toString());
        assertEquals("[1.16.5]", Origin.hints("foo_1.16.5-3.2.jar", "3.2").toString());
        assertEquals("[26.2]", Origin.hints("thing-26.2-1.0.jar", "1.0").toString());
        assertEquals("[]", Origin.hints("mod-3.4.5.jar", "3.4.5").toString());
        assertEquals("[]", Origin.hints("mod-1.99.0.jar", "1.99.0").toString(), "looks like a version of Minecraft and is none");
    }

    @Test
    void theHighestIdTellsTheEarliestPossibleVersion() {
        assertEquals("1.14", Origin.earliest(new HashSet<>(Arrays.asList("class_1", "method_5"))).toString());
        assertEquals("1.21.11", Origin.earliest(new HashSet<>(Arrays.asList("class_12465", "method_5"))).toString());
        assertTrue(Origin.earliest(new HashSet<>(Arrays.asList("method_60654"))).atLeast("1.21"));
        assertNull(Origin.earliest(new HashSet<>(Arrays.asList("method_9999999"))), "newer than anything known");
        assertNull(Origin.earliest(new HashSet<>()));
    }
}
