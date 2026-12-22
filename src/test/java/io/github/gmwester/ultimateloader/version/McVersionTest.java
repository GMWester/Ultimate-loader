package io.github.gmwester.ultimateloader.version;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class McVersionTest {
    @Test
    void ordersReleasesAcrossTheChangeOfNumbering() {
        List<String> ordered = Arrays.asList("1.2.5", "1.7.10", "1.12.2", "1.14", "1.14.4", "1.20", "1.20.1",
                "1.21.1", "1.21.11", "26.1", "26.1.2", "26.4", "26.4.1");
        for (int i = 0; i + 1 < ordered.size(); i++) {
            assertTrue(McVersion.parse(ordered.get(i)).compareTo(McVersion.parse(ordered.get(i + 1))) < 0,
                    ordered.get(i) + " should come before " + ordered.get(i + 1));
        }
    }

    @Test
    void previewsComeBeforeTheirRelease() {
        List<String> ordered = Arrays.asList("1.20.4", "24w14a", "1.20.5-pre1", "1.20.5-rc2", "1.20.5", "26.1-snapshot-3",
                "26.1-pre-1", "26.1-rc-1", "26.1");
        for (int i = 0; i + 1 < ordered.size(); i++) {
            assertTrue(McVersion.parse(ordered.get(i)).compareTo(McVersion.parse(ordered.get(i + 1))) < 0,
                    ordered.get(i) + " should come before " + ordered.get(i + 1));
        }
    }

    @Test
    void understandsFabricsSpellingOfPreviews() {
        assertEquals(0, McVersion.parse("1.20.5-beta.1").compareTo(McVersion.parse("1.20.5-pre1")));
        assertEquals(0, McVersion.parse("1.20.5-alpha.24.14.a").compareTo(McVersion.parse("24w14a")));
        assertTrue(McVersion.parse("1.20.5-").compareTo(McVersion.parse("24w14a")) < 0);
    }

    @Test
    void trailingZeroIsTheSameVersion() {
        assertEquals(McVersion.parse("1.20"), McVersion.parse("1.20.0"));
        assertEquals(McVersion.parse("1.20").hashCode(), McVersion.parse("1.20.0").hashCode());
    }

    @Test
    void rejectsTextThatIsNotAVersion() {
        for (String bad : Arrays.asList("", "${mcversion}", "latest", "abc", "extra mc version")) {
            assertNull(McVersion.parse(bad), bad);
        }
        assertNull(McVersion.parse(null));
    }

    @Test
    void knowsTheReleaseList() {
        List<McVersion> all = Releases.all();
        assertTrue(all.contains(McVersion.parse("1.16.5")));
        assertTrue(all.contains(McVersion.parse("26.4.1")));
        assertFalse(all.contains(McVersion.parse("1.16.9")));
        List<McVersion> sorted = new java.util.ArrayList<>(all);
        Collections.sort(sorted);
        assertEquals(sorted, all);
    }
}
