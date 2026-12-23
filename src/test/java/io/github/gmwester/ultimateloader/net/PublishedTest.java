package io.github.gmwester.ultimateloader.net;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PublishedTest {
    private static String file(String name, String url, boolean primary) {
        return "{\"filename\": \"" + name + "\", \"url\": \"" + url + "\", \"primary\": " + primary + ", \"hashes\": {\"sha1\": \"abc\"}}";
    }

    @Test
    void takesTheMainFileOfTheNewestBuild() {
        Published.Build build = Published.newest("[{\"files\": [" + file("kff-sources.jar", "https://cdn.modrinth.com/a", false) + "," + file("kff-6.6.jar", "https://cdn.modrinth.com/b", true) + "]},"
                + "{\"files\": [" + file("kff-6.5.jar", "https://cdn.modrinth.com/c", true) + "]}]");
        assertEquals("kff-6.6.jar https://cdn.modrinth.com/b abc", build.name + " " + build.address + " " + build.sha1);
        assertNull(Published.newest("[]"));
    }

    @Test
    void takesNothingFromElsewhereAndNoOddNames() {
        assertNull(Published.newest("[{\"files\": [" + file("a.jar", "https://example.com/a.jar", true) + "]}]"));
        assertNull(Published.newest("[{\"files\": [" + file("../../a.jar", "https://cdn.modrinth.com/a", true) + "]}]"));
    }
}
