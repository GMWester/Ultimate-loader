package io.github.gmwester.ultimateloader.agent;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.plan.Decision;
import io.github.gmwester.ultimateloader.plan.Route;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LastStartTest {
    @TempDir Path game;
    private Decision iron;
    private Decision map;
    private Decision helper;
    private List<Decision> all;

    @BeforeEach
    void setUp() throws IOException {
        iron = mod("ferritecore", "malte0811/ferritecore/fastmap/FastMap");
        map = mod("minimap", "some/map/Drawer");
        helper = mod("helper", "some/helper/Exit");
        all = Arrays.asList(iron, map, helper);
    }

    private Decision mod(String id, String cls) throws IOException {
        ModFile file = ModReader.read(Jars.write(game.resolve("mods/" + id + ".jar"), "fabric.mod.json", "{\"id\":\"" + id + "\",\"version\":\"1\"}", cls + ".class", id));
        return new Decision(file, file.identities().get(0), McVersion.parse("1.20.1"), Route.TRANSLATE, "");
    }

    private LastStart start() {
        return new LastStart(game, "1.21.1 neoforge");
    }

    /** One start of the game that leaves a crash report. */
    private void crash(String report) throws IOException {
        LastStart now = start();
        now.learn(all);
        now.begin(all);
        Files.createDirectories(game.resolve("crash-reports"));
        Files.write(game.resolve("crash-reports/crash-client.txt"), report.getBytes(StandardCharsets.UTF_8));
    }

    private String verdict() {
        LastStart next = start();
        next.learn(all);
        StringBuilder text = new StringBuilder();
        for (Decision d : all) text.append(next.leftOut(d) == null ? "" : d.mod().id + " ");
        return text.toString().trim();
    }

    private static final String REPORT = "---- Minecraft Crash Report ----\nDescription: Initializing game\n\njava.lang.ExceptionInInitializerError: null\n"
            + "\tat TRANSFORMER/minecraft@1.21.1/net.minecraft.world.level.material.Fluids.<clinit>(Fluids.java:8) ~[client.jar%23177!/:?] {re:mixin,pl:mixin:APP:minimap.mixins.json:Fluids from mod minimap}\n"
            + "Caused by: java.lang.NullPointerException: Cannot invoke \"malte0811.ferritecore.fastmap.FastMap.withUnsafe(int)\" because it is null\n"
            + "\tat TRANSFORMER/minecraft@1.21.1/net.minecraft.world.level.block.state.StateHolder.redirect$zzd000$ferritecore$getNeighborFromFastMap(StateHolder.java:537) ~[client.jar:?]\n"
            + "\tat TRANSFORMER/minecraft@1.21.1/net.minecraft.world.level.block.state.StateHolder.setValue(StateHolder.java:127) ~[client.jar:?]\n\t... 27 more\n\nA detailed walkthrough\n";

    @Test
    void theModBehindACrashIsLeftOutNextTime() throws IOException {
        assertEquals("", verdict());
        crash(REPORT);
        assertEquals("ferritecore", verdict());
        assertTrue(start().leftOut(iron).contains("NullPointerException"), start().leftOut(iron));
        // It stays out, and says so where the player can change it.
        assertEquals("ferritecore", verdict());
        Path list = game.resolve("ultimate-loader/left-out.json");
        assertTrue(new String(Files.readAllBytes(list), StandardCharsets.UTF_8).contains("ferritecore.jar"));
        Files.delete(list);
        assertEquals("", verdict());
    }

    @Test
    void itsOwnCodeGivesAModAway() throws IOException {
        crash("java.lang.IllegalStateException: Pose stack not empty\n\tat java.base/java.util.Objects.requireNonNull(Objects.java:259)\n\tat TRANSFORMER/minimap@2/some.map.Drawer$1.draw(Drawer.java:3) ~[x.jar:?]\n");
        assertEquals("minimap", verdict());
    }

    @Test
    void soDoesAMixinThatCannotBeApplied() throws IOException {
        crash("org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered\n\tat MC-BOOTSTRAP/a.b(c.java:1)\n"
                + "Caused by: org.spongepowered.asm.mixin.injection.throwables.InvalidInjectionException: Invalid descriptor on helper.mixins.json:SomeMixin from mod helper->@Inject::x(I)V!\n\tat MC-BOOTSTRAP/a.b(c.java:1)\n");
        assertEquals("helper", verdict());
    }

    @Test
    void aModThatEndsTheGameIsNoticedToo() throws IOException {
        LastStart now = start();
        now.learn(all);
        now.begin(all);
        now.ended(new StackTraceElement[] {new StackTraceElement("java.lang.Runtime", "exit", "Runtime.java", 1), new StackTraceElement("some.helper.Exit", "check", "Exit.java", 7)}, null);
        assertEquals("helper", verdict());
        assertTrue(start().leftOut(helper).contains("ended the game"), start().leftOut(helper));
    }

    @Test
    void theGameEndingAsUsualIsNobodysFault() throws IOException {
        LastStart now = start();
        now.learn(all);
        now.begin(all);
        now.ended(new StackTraceElement[] {new StackTraceElement("java.lang.Runtime", "exit", "Runtime.java", 1), new StackTraceElement("net.minecraft.client.Minecraft", "destroy", "Minecraft.java", 7)}, null);
        assertEquals("", verdict());
        // Nor is a start that was simply cut short.
        start().begin(all);
        assertEquals("", verdict());
    }

    @Test
    void aModThatHasRunInAWorldIsNotTakenAway() throws IOException {
        LastStart now = start();
        now.learn(all);
        now.begin(all);
        now.good();
        assertEquals("", verdict());
        // Its things may be in that world by now, and leaving it out would delete them.
        crash(REPORT);
        assertEquals("", verdict());
    }

    @Test
    void twoFailedStartsWithoutACulpritLeaveOutAllThatAreNew() throws IOException {
        String unclear = "java.lang.OutOfMemoryError: Java heap space\n\tat java.base/java.util.Arrays.copyOf(Arrays.java:1)\n";
        crash(unclear);
        assertEquals("", verdict());
        crash(unclear);
        assertEquals("ferritecore minimap helper", verdict());
    }

    @Test
    void aNewVersionOfTheModOrAnotherGameGetsAnotherChance() throws IOException {
        crash(REPORT);
        assertEquals("ferritecore", verdict());
        LastStart other = new LastStart(game, "1.21.4 neoforge");
        other.learn(all);
        assertNull(other.leftOut(iron));
    }
}
