package io.github.gmwester.ultimateloader.fabric;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.host.Side;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.util.Files2;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BundleTest {
    private static final Path FABRIC = Paths.get(System.getProperty("test.fabricLoader"));
    @TempDir Path dir;

    @AfterEach
    void tearDown() {
        for (String key : new ArrayList<>(System.getProperties().stringPropertyNames())) {
            if (key.startsWith("ultimateloader.")) System.clearProperty(key);
        }
    }

    private Host host(String game, Loader loader, Side side) {
        return new Host(McVersion.parse(game), loader, "1", side, dir);
    }

    private static Map<String, byte[]> compile(String... sources) {
        Map<String, byte[]> api = new TreeMap<>();
        try (JarSet jar = new JarSet(FABRIC)) {
            for (String name : jar.names()) {
                if (name.startsWith("net/fabricmc/api/") || name.startsWith("net/fabricmc/loader/api/")) api.put(name, jar.find(name));
            }
        }
        return Sources.compile(api, sources);
    }

    private static Object[] files(Map<String, byte[]> classes, Object... more) {
        List<Object> all = new ArrayList<>(Arrays.asList(Sources.entries(classes)));
        all.addAll(Arrays.asList(more));
        return all.toArray();
    }

    private static String text(Path jar, String entry) throws Exception {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry found = zip.getEntry(entry);
            if (found == null) return null;
            try (InputStream in = zip.getInputStream(found)) {
                return new String(Files2.readAll(in), StandardCharsets.UTF_8);
            }
        }
    }

    @Test
    void modsStartAndFindEachOther() throws Exception {
        String log = "public static java.util.List<String> log = new java.util.ArrayList<>();";
        Path a = Jars.write(dir.resolve("a.jar"), files(compile(
                "package a; public class A implements net.fabricmc.api.ModInitializer { " + log + " public static Runnable tool = () -> log.add(\"tool\");"
                        + " public void onInitialize() { net.fabricmc.loader.api.FabricLoader l = net.fabricmc.loader.api.FabricLoader.getInstance();"
                        + " log.add(\"a main \" + l.isModLoaded(\"lib-b\") + l.isModLoaded(\"c\") + ' ' + l.getEnvironmentType() + ' '"
                        + " + l.getModContainer(\"lib-b\").get().getMetadata().getVersion().getFriendlyString() + ' ' + l.getModContainer(\"minecraft\").get().getMetadata().getVersion());"
                        + " for (Runnable r : l.getEntrypoints(\"tools\", Runnable.class)) r.run();"
                        + " l.getModContainer(\"a-mod\").get().findPath(\"assets/a/x.txt\").ifPresent(p -> log.add(\"found \" + p));"
                        + " log.add(l.getModContainer(\"a-mod\").get().getMetadata().getCustomValue(\"k\").getAsObject().get(\"n\").getAsNumber().toString()); }"
                        + " static void server() { log.add(\"a server\"); } static void client() { log.add(\"a client\"); } void helper() { log.add(\"helper\"); } }",
                "package a; public class Broken implements net.fabricmc.api.ModInitializer { public void onInitialize() { throw new IllegalStateException(\"no\"); } }"),
                "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"a-mod\",\"version\":\"1.2+x\",\"name\":\"A \\\"quoted\\\"\",\"custom\":{\"k\":{\"n\":7}},\"entrypoints\":{"
                        + "\"main\":[\"a.Broken\",\"a.A\"],\"server\":[\"a.A::server\"],\"client\":[\"a.A::client\"],\"tools\":[\"a.A::tool\",{\"value\":\"a.A::helper\"}]}}",
                "assets/a/x.txt", "x", "META-INF/jars/b-1.jar", Jars.bytes("fabric.mod.json", "{\"id\":\"lib-b\",\"version\":\"1.0.0\"}")));
        Path b = Jars.write(dir.resolve("b.jar"), "fabric.mod.json", "{\"id\":\"lib-b\",\"version\":\"2.0.0\"}");
        Bundle bundle = new Bundle(host("1.20.1", Loader.FORGE, Side.SERVER), Collections.<String>emptyList());
        bundle.add(a);
        bundle.add(b);
        Path out = dir.resolve("out/bundle.jar");
        bundle.write(out, FABRIC, null, 15);

        System.setProperty("ultimateloader.side", "server");
        System.setProperty("ultimateloader.game", "1.20.1");
        System.setProperty("ultimateloader.gameDir", dir.toString());
        System.setProperty("ultimateloader.fabricJar", out.toString());
        try (URLClassLoader game = new URLClassLoader(new URL[] {out.toUri().toURL()}, null)) {
            Class<?> start = game.loadClass("io.github.gmwester.ultimateloader.bridge.FabricStart");
            for (int i = 0; i < 2; i++) start.getMethod("run", Class.class).invoke(null, String.class);
            assertEquals("[a main truefalse SERVER 2.0.0 1.20.1, tool, helper, found /assets/a/x.txt, 7, a server]",
                    game.loadClass("a.A").getField("log").get(null).toString());
            // Some old mods use the way in that Fabric had first.
            assertNotNull(game.loadClass("net.fabricmc.loader.FabricLoader").getField("INSTANCE").get(null));
        }
    }

    @Test
    void theResultIsAModForForge() throws Exception {
        Path a = Jars.write(dir.resolve("a.jar"), "fabric.mod.json", "{\"id\":\"a-mod\",\"version\":\"1.2\",\"name\":\"A \\\"quoted\\\"\",\"mixins\":[\"m.json\",{\"config\":\"c.json\",\"environment\":\"client\"}]}",
                "m.json", "{\"package\":\"a.mixin\"}", "c.json", "{}");
        Path b = Jars.write(dir.resolve("b.jar"), "fabric.mod.json", "{\"id\":\"a_mod\",\"version\":\"3\",\"mixins\":[\"m.json\"]}", "m.json", "{\"package\":\"b.mixin\"}");
        Bundle bundle = new Bundle(host("1.20.1", Loader.FORGE, Side.SERVER), Collections.singleton("com/llamalad7/mixinextras/X"));
        bundle.add(a);
        bundle.add(b);
        Path out = dir.resolve("bundle.jar");
        bundle.write(out, FABRIC, null, 15);
        List<String> ids = new ArrayList<>();
        for (ModInfo mod : ModReader.read(out).identities()) ids.add(mod.loader + " " + mod.id + " " + mod.name + " " + mod.version);
        assertEquals("[FORGE a_mod A \"quoted\" 1.2]", ids.toString().replaceAll(", .*", "]"));
        assertTrue(text(out, "META-INF/mods.toml").contains("modId=\"a_mod_x\""));
        assertTrue(text(out, "META-INF/MANIFEST.MF").contains("MixinConfigs: m.json,a_mod.m.json"));
        assertTrue(text(out, "m.json").contains("a.mixin"));
        assertTrue(text(out, "a_mod.m.json").contains("b.mixin"));
        assertNull(text(out, "c.json"));
        assertEquals(15, ((Number) ((Map<?, ?>) Json.parseObject(text(out, "pack.mcmeta")).get("pack")).get("pack_format")).intValue());

        Bundle neo = new Bundle(host("26.4.1", Loader.NEOFORGE, Side.CLIENT), Collections.<String>emptyList());
        neo.add(a);
        neo.write(out, FABRIC, null, Json.parse("{\"resource_major\":90,\"resource_minor\":1,\"data_major\":110,\"data_minor\":0}"));
        assertNull(text(out, "META-INF/mods.toml"));
        String toml = text(out, "META-INF/neoforge.mods.toml");
        for (String config : new String[] {"m.json", "c.json", "ultimateloader.mixinextras.json"}) assertTrue(toml.contains("[[mixins]]\nconfig=\"" + config + "\""), toml);
        assertNotNull(text(out, "com/llamalad7/mixinextras/MixinExtrasBootstrap.class"));
        assertNotNull(text(out, "c.json"));
    }

    @Test
    void filesAreJoinedAndTheHostsClassesLeftOut() throws Exception {
        Map<String, byte[]> classes = compile("package lib; public class Shared { }", "package own; public class S implements Runnable { public void run() {} }");
        Path a = Jars.write(dir.resolve("a.jar"), files(classes, "fabric.mod.json", "{\"id\":\"a\"}", "data/minecraft/tags/block/x.json", "{\"values\":[\"a:1\",\"b:1\"]}",
                "assets/a/lang/en_us.json", "{\"k\":\"A\"}", "META-INF/services/java.lang.Runnable", "own.S\nown.Gone\n", "META-INF/services/x.Y", "lib.Shared"));
        Path b = Jars.write(dir.resolve("b.jar"), "fabric.mod.json", "{\"id\":\"b\"}", "data/minecraft/tags/block/x.json", "{\"values\":[\"b:1\",\"b:2\"]}",
                "assets/a/lang/en_us.json", "{\"k\":\"B\",\"l\":\"B\"}", "META-INF/services/java.lang.Runnable", "own.S");
        Bundle bundle = new Bundle(host("1.21.1", Loader.NEOFORGE, Side.SERVER), Collections.singleton("lib/Other"));
        bundle.add(a);
        bundle.add(b);
        Path out = dir.resolve("bundle.jar");
        bundle.write(out, FABRIC, null, null);
        assertEquals("{values=[a:1, b:1, b:2]}", Json.parseObject(text(out, "data/minecraft/tags/block/x.json")).toString());
        assertEquals("{k=A, l=B}", Json.parseObject(text(out, "assets/a/lang/en_us.json")).toString());
        assertEquals("own.S\n", text(out, "META-INF/services/java.lang.Runnable"));
        assertNull(text(out, "META-INF/services/x.Y"));
        assertNull(text(out, "lib/Shared.class"));
        assertNotNull(text(out, "own/S.class"));
    }

    @Test
    void partsForTheOtherSideGo() throws Exception {
        String source = "package a; import net.fabricmc.api.*; @EnvironmentInterface(value = EnvType.CLIENT, itf = Runnable.class)"
                + " public class A implements Runnable, Cloneable { @Environment(EnvType.CLIENT) public int c; @Environment(EnvType.SERVER) public int s;"
                + " @Environment(EnvType.CLIENT) public void run() {} public void both() {} }";
        byte[] original = compile(source).get("a/A");
        ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) {
                byte[] content = OtherSide.remove(original, Side.SERVER);
                return defineClass(name, content, 0, content.length);
            }
        };
        Class<?> type = loader.loadClass("a.A");
        assertEquals("[interface java.lang.Cloneable]", Arrays.toString(type.getInterfaces()));
        assertEquals("[public int a.A.s]", Arrays.toString(type.getDeclaredFields()));
        assertEquals("[public void a.A.both()]", Arrays.toString(type.getDeclaredMethods()));
        String[] forge = {"package net.neoforged.api.distmarker; public enum Dist { CLIENT, DEDICATED_SERVER }", "package net.neoforged.api.distmarker; import java.lang.annotation.*; @Retention(RetentionPolicy.RUNTIME) public @interface OnlyIn { Dist value(); }",
                "package a; import net.neoforged.api.distmarker.*; public class C { @OnlyIn(Dist.CLIENT) public void c() {} @OnlyIn(Dist.DEDICATED_SERVER) public void s() {} }"};
        byte[] marked = Sources.compile(forge).get("a/C");
        String left = new String(OtherSide.remove(marked, Side.SERVER), StandardCharsets.ISO_8859_1);
        assertEquals(1, io.github.gmwester.ultimateloader.game.ClassInfo.read(OtherSide.remove(marked, Side.SERVER)).methodsNamed("s").size(), left);
        assertEquals(0, io.github.gmwester.ultimateloader.game.ClassInfo.read(OtherSide.remove(marked, Side.SERVER)).methodsNamed("c").size());
        byte[] plain = compile("package a; public class B { }").get("a/B");
        assertSame(plain, OtherSide.remove(plain, Side.SERVER));
    }

    /** Java looks at all methods of a class before it runs the first, and stops when one names a class that is not there. */
    @Test
    void whatOnlyTheOtherSideUsedGoesAlong() {
        byte[] content = compile("package a; import net.fabricmc.api.*; import java.util.function.*; public class A { @Environment(EnvType.CLIENT) public Object c() { Supplier<Object> s = () -> { Supplier<Object> t = () -> 1; return t.get(); }; return own(s) + both(); }"
                + " public Object s() { Supplier<Object> s = () -> 2; return s.get() + both(); } private static String own(Supplier<Object> s) { return \"\" + s.get(); } private static String both() { return \"\"; } }").get("a/A");
        io.github.gmwester.ultimateloader.game.ClassInfo left = io.github.gmwester.ultimateloader.game.ClassInfo.read(OtherSide.remove(content, Side.SERVER));
        List<String> names = left.methods.values().stream().map(m -> m.name.replaceAll("lambda\\$(\\w+)\\$.*", "lambda $1")).sorted().collect(java.util.stream.Collectors.toList());
        assertEquals("[<init>, both, lambda s, s]", names.toString());
    }
}
