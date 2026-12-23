package io.github.gmwester.ultimateloader.agent;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StartHookTest {
    private static Class<?> load(String wanted, String... sources) throws Exception {
        Map<String, byte[]> classes = Sources.compile(sources);
        return new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] content = classes.get(name.replace('.', '/'));
                if (content == null) throw new ClassNotFoundException(name);
                byte[] changed = new StartHook().transform(this, name.replace('.', '/'), null, null, content);
                if (changed != null) content = changed;
                return defineClass(name, content, 0, content.length);
            }
        }.loadClass(wanted);
    }

    private static final String START = "package io.github.gmwester.ultimateloader.bridge; public class FabricStart { public static String by = \"\"; public static void run(Class<?> c) { by += c.getSimpleName() + ' '; } }";

    @Test
    void registrationStartsTheMods() throws Exception {
        Class<?> forge = load("net.minecraftforge.registries.GameData", START,
                "package net.minecraftforge.registries; public class GameData { public static String postRegisterEvents() { return io.github.gmwester.ultimateloader.bridge.FabricStart.by; } public static String freezeData() { return io.github.gmwester.ultimateloader.bridge.FabricStart.by; } }");
        assertEquals("", forge.getMethod("freezeData").invoke(null));
        assertEquals("GameData ", forge.getMethod("postRegisterEvents").invoke(null));
        Class<?> neo = load("net.neoforged.neoforge.registries.RegistryManager", START,
                "package net.neoforged.neoforge.registries; public class RegistryManager { public String postRegisterEvents() { return io.github.gmwester.ultimateloader.bridge.FabricStart.by; }"
                        + " public static String postRegisterEvent(int registry) { return io.github.gmwester.ultimateloader.bridge.FabricStart.by; } }");
        assertEquals("", neo.getMethod("postRegisterEvents").invoke(neo.getConstructor().newInstance()));
        assertEquals("RegistryManager ", neo.getMethod("postRegisterEvent", int.class).invoke(null, 1));
    }

    @Test
    void forgesRegistriesLetEveryoneIn() throws Exception {
        Class<?> type = load("net.minecraftforge.registries.NamespacedWrapper", "package net.minecraftforge.registries; public class NamespacedWrapper {"
                + " private boolean locked = true; public String add() { if (locked) throw new IllegalStateException(); return \"in\"; } }");
        assertEquals("in", type.getMethod("add").invoke(type.getConstructor().newInstance()));
    }

    @Test
    void otherClassesStayAsTheyAre() {
        assertNull(new StartHook().transform(null, "net/minecraft/Block", null, null, new byte[0]));
    }
}
