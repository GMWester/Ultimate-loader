package io.github.gmwester.ultimateloader.report;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.host.Side;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReportTest {
    private static Report sample() {
        Report report = new Report("0.1.0", new Host(McVersion.parse("1.21.1"), Loader.NEOFORGE, "21.1.268", Side.CLIENT, Paths.get(".")));
        report.add(new Report.Entry("fine.jar", 10, "fine", "Fine", "1.0", "NeoForge", "1.21.1", Status.NATIVE, Collections.<String>emptyList()));
        report.add(new Report.Entry("old.jar", 20, "old", "Old Mod", "2.0", "Fabric", "1.16.5", Status.PARTIAL,
                Arrays.asList("The minimap does not fit this version and is switched off.")));
        report.add(new Report.Entry("bad.jar", 0, "", "", "", "", "", Status.SKIPPED, Arrays.asList("This file is empty.")));
        return report;
    }

    @Test
    void theLauncherCanReadIt() {
        Map<String, Object> json = Json.parseObject(sample().toJson());
        assertEquals(1L, json.get("format"));
        assertEquals("1.21.1", ((Map<?, ?>) json.get("host")).get("game"));
        Map<?, ?> old = (Map<?, ?>) ((List<?>) json.get("mods")).get(1);
        assertEquals("old.jar", old.get("file"));
        assertEquals(20L, old.get("size"));
        assertEquals("partial", old.get("status"));
        assertEquals("Fabric", old.get("loader"));
        assertEquals("1.16.5", old.get("madeFor"));
        assertEquals(1, ((List<?>) old.get("notes")).size());
    }

    @Test
    void thePlayerCanReadIt() {
        assertEquals(String.join("\n",
                "Ultimate Loader 0.1.0 on NeoForge 21.1.268, Minecraft 1.21.1",
                "",
                "Runs as is: 1",
                "  Fine 1.0",
                "",
                "Translated, with parts missing: 1",
                "  Old Mod 2.0, made for Fabric 1.16.5",
                "    - The minimap does not fit this version and is switched off.",
                "",
                "Left out: 1",
                "  bad.jar",
                "    - This file is empty.",
                ""), sample().toText());
    }
}
