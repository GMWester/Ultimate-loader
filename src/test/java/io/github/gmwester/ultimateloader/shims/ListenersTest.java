package io.github.gmwester.ultimateloader.shims;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.util.Files2;
import java.io.InputStream;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** The helper that registers listeners, on a bus as strict as NeoForge's. */
class ListenersTest {
    private static final String BUS = "package net.neoforged.bus.api; public interface IEventBus { <T extends Event> T post(T event); void register(Object target); void unregister(Object target);"
            + " <T extends Event> void addListener(EventPriority priority, boolean canceled, Class<T> type, java.util.function.Consumer<T> listener); }";
    private static final String STRICT = "package fake; import net.neoforged.bus.api.*; import java.util.*; import java.util.function.*; public class Bus implements IEventBus {"
            + " public final List<Object> whole = new ArrayList<>(); final Map<Object, Class<?>> parts = new LinkedHashMap<>(); public final List<String> priorities = new ArrayList<>();"
            + " public void register(Object t) { Class<?> c = t instanceof Class ? (Class<?>) t : t.getClass(); int n = 0; for (java.lang.reflect.Method m : c.getDeclaredMethods()) if (m.isAnnotationPresent(SubscribeEvent.class)) {"
            + " if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) != (t instanceof Class)) throw new IllegalArgumentException(\"static\"); n++; }"
            + " if (n == 0) throw new IllegalArgumentException(\"none\"); whole.add(t); }"
            + " public void unregister(Object t) { whole.remove(t); parts.remove(t); }"
            + " public <T extends Event> void addListener(EventPriority p, boolean c, Class<T> type, Consumer<T> l) { parts.put(l, type); priorities.add(p + \" \" + c); }"
            + " @SuppressWarnings(\"unchecked\") public <T extends Event> T post(T e) { for (Map.Entry<Object, Class<?>> l : new ArrayList<>(parts.entrySet())) if (l.getValue().isInstance(e)) ((Consumer<Object>) l.getKey()).accept(e); return e; } }";
    private static final String MOD = "package mod; import net.neoforged.bus.api.*; public class Mod { public static String log = \"\"; public static class Tick extends Event { }"
            + " public static class Nothing { public void helper() { } }"
            + " public static class Plain { @SubscribeEvent public void on(Tick t) { log += \"plain \"; } }"
            + " public static class Mixed { @SubscribeEvent(priority = EventPriority.LOW, receiveCanceled = true) public void on(Tick t) { log += \"own \"; } @SubscribeEvent public static void all(Tick t) { log += \"all \"; } @SubscribeEvent public void odd(String s) { } }"
            + " public static class Child extends Mixed { @Override public void on(Tick t) { log += \"child \"; } } }";

    private final Map<String, byte[]> classes = new TreeMap<>(Sources.compile(BUS, STRICT, MOD, "package net.neoforged.bus.api; public class Event { }", "package net.neoforged.bus.api; public enum EventPriority { NORMAL, LOW }",
            "package net.neoforged.bus.api; import java.lang.annotation.*; @Retention(RetentionPolicy.RUNTIME) public @interface SubscribeEvent { EventPriority priority() default EventPriority.NORMAL; boolean receiveCanceled() default false; }"));

    private Object bus;
    private ClassLoader loader;

    private void with(String what, Object target) throws Exception {
        Class<?> listeners = loader.loadClass("io.github.gmwester.ultimateloader.shims.Listeners");
        listeners.getMethod(what, loader.loadClass("net.neoforged.bus.api.IEventBus"), Object.class).invoke(null, bus, target);
    }

    private Object made(String name) throws Exception {
        return loader.loadClass("mod.Mod$" + name).getDeclaredConstructor().newInstance();
    }

    private String tick() throws Exception {
        java.lang.reflect.Field log = loader.loadClass("mod.Mod").getField("log");
        log.set(null, "");
        bus.getClass().getMethod("post", loader.loadClass("net.neoforged.bus.api.Event")).invoke(bus, made("Tick"));
        return log.get(null).toString();
    }

    @Test
    void whatFitsIsTakenAndTheRestDoesNotMatter() throws Exception {
        String helper = "io/github/gmwester/ultimateloader/shims/Listeners";
        try (InputStream in = ListenersTest.class.getResourceAsStream("/io/github/gmwester/ultimateloader/shim-files/" + helper + ".class.bin")) {
            classes.put(helper, Files2.readAll(in));
        }
        loader = Sources.loader(classes);
        bus = loader.loadClass("fake.Bus").getDeclaredConstructor().newInstance();
        with("register", made("Nothing")); // many mods do this, and it is not worth a crash
        Object plain = made("Plain");
        with("register", plain);
        assertEquals(java.util.Collections.singletonList(plain), bus.getClass().getField("whole").get(bus), "left to the bus, which is quicker");
        with("unregister", plain);
        assertEquals("[]", bus.getClass().getField("whole").get(bus).toString());

        Object mixed = made("Mixed");
        with("register", mixed);
        assertEquals("own ", tick());
        assertEquals("[LOW true]", bus.getClass().getField("priorities").get(bus).toString());
        with("register", loader.loadClass("mod.Mod$Mixed"));
        assertEquals("own all ", tick());
        with("unregister", mixed);
        assertEquals("all ", tick());
        with("register", made("Child"));
        assertEquals("all child ", tick());
    }
}
