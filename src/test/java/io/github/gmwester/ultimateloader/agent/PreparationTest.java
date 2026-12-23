package io.github.gmwester.ultimateloader.agent;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.plan.Decision;
import io.github.gmwester.ultimateloader.plan.Route;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PreparationTest {
    @TempDir Path temp;

    private Decision decision(String id, Route route) throws IOException {
        ModFile file = ModReader.read(Jars.write(temp.resolve(id + ".jar"), "fabric.mod.json", "{\"id\":\"" + id + "\",\"version\":\"1\"}"));
        return new Decision(file, file.identities().get(0), McVersion.parse("1.21.1"), route, "");
    }

    @Test
    void aModThatOnlySaysItRunsHereNoLongerCountsAsBeingHere() throws IOException {
        Decision honest = decision("honest", Route.NATIVE);
        Decision older = decision("older", Route.NATIVE);
        Decision foreign = decision("foreign", Route.TRANSLATE);
        List<Decision> plan = new ArrayList<>(Arrays.asList(honest, older, foreign));
        assertEquals(Arrays.asList(honest.file(), older.file()), Preparation.asIs(plan));

        assertTrue(Preparation.lookAgain(plan, d -> d == older ? McVersion.parse("1.20.1") : null));
        assertEquals(Route.TRANSLATE, plan.get(1).route());
        assertEquals("1.20.1", plan.get(1).madeFor().toString());
        assertEquals(Arrays.asList(honest.file()), Preparation.asIs(plan));

        // What is translated anyway changes nothing for the others.
        assertFalse(Preparation.lookAgain(plan, d -> d == foreign ? McVersion.parse("1.18.2") : null));
        assertEquals("1.18.2", plan.get(2).madeFor().toString());
    }
}
