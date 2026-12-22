package io.github.gmwester.ultimateloader.net;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.version.McVersion;
import org.junit.jupiter.api.Test;

class FabricApiTest {
    private static String newest(String game, String... versions) {
        StringBuilder list = new StringBuilder();
        for (String v : versions) list.append("<version>").append(v).append("</version>\n");
        return FabricApi.newest(list.toString(), McVersion.parse(game));
    }

    @Test
    void picksTheNewestBuildForTheGame() {
        assertEquals("0.116.10+1.21.1", newest("1.21.1", "0.116.9+1.21.1", "0.116.10+1.21.1", "0.140.0+1.21.4", "0.99.0+1.21"));
        assertEquals("0.99.0+1.21", newest("1.21.7", "0.99.0+1.21", "0.140.0+1.21.4"), "one for the whole family is better than none");
        assertEquals("0.28.5+1.14", newest("1.14.4", "0.28.4+1.14", "0.28.5+1.14", "0.3.0-pre+build.150", "0.2.7+build.127"));
        assertNull(newest("1.13.2", "0.28.5+1.14"));
    }
}
