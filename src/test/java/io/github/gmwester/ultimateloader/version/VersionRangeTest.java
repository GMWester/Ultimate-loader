package io.github.gmwester.ultimateloader.version;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class VersionRangeTest {
    private static void matches(VersionRange range, String yes, String no) {
        for (String v : yes.split(" ")) assertTrue(range.contains(McVersion.parse(v)), range + " should contain " + v);
        for (String v : no.split(" ")) assertFalse(range.contains(McVersion.parse(v)), range + " should not contain " + v);
    }

    @Test
    void fabricRanges() {
        matches(VersionRange.fabric("1.20.1"), "1.20.1", "1.20 1.20.2");
        matches(VersionRange.fabric("~1.20"), "1.20 1.20.6", "1.19.4 1.21");
        matches(VersionRange.fabric("~1.20.2"), "1.20.2 1.20.6", "1.20.1 1.21");
        matches(VersionRange.fabric("^1.19.2"), "1.19.2 1.21.11", "1.19.1 26.1");
        matches(VersionRange.fabric("1.20.x"), "1.20 1.20.4", "1.21 1.19.4");
        matches(VersionRange.fabric("1.16.*"), "1.16 1.16.5", "1.17");
        matches(VersionRange.fabric(">=1.16.2 <1.17"), "1.16.2 1.16.5", "1.16.1 1.17");
        matches(VersionRange.fabric(">=1.20.5-"), "1.20.5 1.21", "1.20.4");
        assertTrue(VersionRange.fabric("*").contains(McVersion.parse("26.4.1")));
    }

    @Test
    void fabricListMeansAnyOf() {
        matches(VersionRange.fabric(Arrays.asList("1.16.5", "1.18.x")), "1.16.5 1.18.2", "1.17 1.16.4");
    }

    @Test
    void quiltReadsABareVersionAsThatOneOrLater() {
        matches(VersionRange.quilt("1.18.2"), "1.18.2 1.21", "1.18.1 26.1");
        matches(VersionRange.quilt("=1.18.2"), "1.18.2", "1.19");
    }

    @Test
    void mavenRanges() {
        matches(VersionRange.maven("[1.20.1,1.21)"), "1.20.1 1.20.6", "1.20 1.21");
        matches(VersionRange.maven("[1.16.5]"), "1.16.5", "1.16.4 1.17");
        matches(VersionRange.maven("[1.16,)"), "1.16 26.1", "1.15.2");
        matches(VersionRange.maven("(,1.12.2]"), "1.7.10 1.12.2", "1.13");
        matches(VersionRange.maven("[1.12],[1.12.2,1.13)"), "1.12 1.12.2", "1.12.1 1.13");
        matches(VersionRange.maven("1.18.2"), "1.18.2 1.19", "1.18.1");
    }

    @Test
    void unreadableRangeAcceptsAnythingAndSaysSo() {
        VersionRange range = VersionRange.maven("${minecraft_version_range}");
        assertTrue(range.isUnknown());
        assertTrue(range.contains(McVersion.parse("1.20.1")));
        assertTrue(VersionRange.fabric(null).isUnknown());
        assertFalse(VersionRange.fabric("*").isUnknown());
    }

    @Test
    void listsTheReleasesItCovers() {
        assertEquals("[1.20.5, 1.20.6]", VersionRange.fabric(">=1.20.5 <1.21").releases().toString());
        assertEquals("[1.16.5]", VersionRange.maven("[1.16.5]").releases().toString());
    }
}
