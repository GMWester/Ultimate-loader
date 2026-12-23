package io.github.gmwester.ultimateloader.agent;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LateStartTest {
    @TempDir Path dir;

    @Test
    void theLoadersFirstLineCallsBackOnce() throws Exception {
        byte[] original = Sources.compile("package cpw.mods.bootstraplauncher; public class BootstrapLauncher { public static void main(String... args) { args[0] += \" started\"; } }")
                .get("cpw/mods/bootstraplauncher/BootstrapLauncher");
        byte[] changed = new LateStart().transform(null, "cpw/mods/bootstraplauncher/BootstrapLauncher", null, null, original);
        Class<?> type = new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) {
                return defineClass(name, changed, 0, changed.length);
            }
        }.loadClass("cpw.mods.bootstraplauncher.BootstrapLauncher");
        String[] args = {"game"};
        Agent.pending = () -> args[0] += " prepared";
        for (int i = 0; i < 2; i++) type.getMethod("main", String[].class).invoke(null, (Object) args);
        assertEquals("game prepared started started", args[0]);
        assertNull(new LateStart().transform(null, "a/B", null, null, original));
    }

    @Test
    void onlyWaitsWhenThereIsSomethingToWaitFor() {
        Properties system = new Properties();
        system.setProperty("user.dir", dir.toString());
        system.setProperty("java.class.path", dir.resolve("libraries/x/ForgeWrapper-prism.jar").toString());
        assertTrue(new Preparation(system).isTooEarly("game=1.20.1,loader=forge,loaderVersion=47.4.32,side=client"));
        assertFalse(new Preparation(system).isTooEarly("game=1.20.1,loader=fabric,loaderVersion=0.16,side=client"));
        assertFalse(new Preparation(system).isTooEarly("game=1.12.2,loader=forge,loaderVersion=14.23.5.2860,side=client"));
        system.setProperty("java.class.path", dir.resolve("other.jar").toString());
        assertFalse(new Preparation(system).isTooEarly("game=1.20.1,loader=forge,loaderVersion=47.4.32,side=client"));
    }
}
