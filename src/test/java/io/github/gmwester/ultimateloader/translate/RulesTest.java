package io.github.gmwester.ultimateloader.translate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.link.AcrossNames;
import io.github.gmwester.ultimateloader.link.Chain;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RulesTest {
    @TempDir Path dir;
    private Notes notes;

    private Object play(String[] oldGame, String[] newGame, String rules, String mod) throws Exception {
        Map<String, byte[]> before = Sources.compile(oldGame);
        Map<String, byte[]> after = Sources.compile(newGame);
        JarSet oldJar = new JarSet(Jars.write(dir.resolve("old.jar"), Sources.entries(before)));
        JarSet newJar = new JarSet(Jars.write(dir.resolve("new.jar"), Sources.entries(after)));
        GameIndex from = new GameIndex(oldJar);
        GameIndex host = new GameIndex(newJar);
        Rules parsed = Rules.parse(rules, oldJar.names(), from, new Chain(), newJar.names(), host, new Chain());
        Map<String, byte[]> all = new HashMap<>(after);
        all.putAll(new ClassRewriter("t", new AcrossNames(oldJar.names(), from, newJar.names(), host), from, host, notes = new Notes()).rules(parsed)
                .rewrite(Sources.compile(before, mod)).classes);
        ClassLoader loader = new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] content = all.get(name.replace('.', '/'));
                if (content == null) throw new ClassNotFoundException(name);
                return defineClass(name, content, 0, content.length);
            }
        };
        return loader.loadClass("Mod").getMethod("run").invoke(null);
    }

    @Test
    void constructorsThatBecameFunctionsAndBack() throws Exception {
        String[] constructor = {"package g; public class Id { public final String s; public Id(String s) { this.s = s; } }"};
        String[] function = {"package g; public class Id { public final String s; private Id(String a, String b) { s = a + b; } public static Id parse(String s) { return new Id(\"p:\", s); } }"};
        String rule = "new Id(String) <-> Id.parse(String)  # since 1.21\n";
        assertEquals("p:x", play(constructor, function, rule, "public class Mod { public static Object run() { return new g.Id(\"x\").s; } }"));
        assertEquals("x", play(function, constructor, rule, "public class Mod { public static Object run() { return g.Id.parse(\"x\").s; } }"));
    }

    @Test
    void classesThatWereFoldedIntoOthers() throws Exception {
        assertEquals("lit x!", play(new String[] {"package g; public class Text { public String s() { return \"\"; } }",
                        "package g; public class Literal extends Text { final String t; public Literal(String t) { this.t = t; } public String s() { return t; } public Literal loud() { return this; } }"},
                new String[] {"package g; public abstract class Text { public abstract String s(); public static Mutable literal(String t) { return new Mutable(\"lit \" + t); } }",
                        "package g; public class Mutable extends Text { final String t; Mutable(String t) { this.t = t; } public String s() { return t; } public Mutable loud() { return new Mutable(t + \"!\"); } }"},
                "class Literal -> Mutable\nnew Literal(String) -> Text.literal(String)\n",
                "public class Mod { static g.Literal l = new g.Literal(\"x\"); public static Object run() { g.Text t = l.loud(); return t.s(); } }"));
    }

    @Test
    void fieldsAndMethodsThatMovedOrTurnedIntoEachOther() throws Exception {
        assertEquals("i1 7 9", play(new String[] {"package g; public class Registry { public static String ITEM = \"i\"; public static int count() { return 1; } }",
                        "package g; public class E { public int world = 5; public int age() { return 6; } }"},
                new String[] {"package g; public class Registries { public static String ITEM = \"i\"; public static int size() { return 1; } }",
                        "package g; public class Registry { }", "package g; public class E { public int age = 9; public int world() { return 7; } }"},
                "Registry.ITEM -> Registries.ITEM\nRegistry.count -> Registries.size\nE.world -> E.world()\nE.age() -> E.age\n",
                "public class Mod { public static Object run() { g.E e = new g.E(); return g.Registry.ITEM + g.Registry.count() + ' ' + e.world + ' ' + e.age(); } }"));
    }

    @Test
    void rulesThatDoNotConcernTheseVersionsAreIgnored() throws Exception {
        String[] game = {"package g; public class A { public static int one() { return 1; } }"};
        assertEquals(1, play(game, game, "Nothing.a -> A.one\nA.two -> A.one\nA.one -> A.three | Gone.x\n", "public class Mod { public static Object run() { return g.A.one(); } }"));
        assertThrows(IllegalArgumentException.class, () -> play(game, game, "A.one => A.two\n", "public class Mod { public static Object run() { return 1; } }"));
    }

    @Test
    void oneCallCanBecomeSeveral() throws Exception {
        String[] before = {"package g; public class Context { static Context c = new Context(); public static Context get() { return c; } public String config(int kind, String spec) { return \"old\"; } public String bus() { return \"old\"; } }"};
        String[] after = {"package g; public class Context { static Context c = new Context(); public static Context get() { return c; } public Container active() { return new Container(); } }",
                "package g; public class Container { public String bus = \"bus\"; public String register(int kind, String spec) { return spec + kind; } }"};
        assertEquals("s7 bus", play(before, after, "Context.config(int, String) -> Context.active().register(int, String)\nContext.bus() -> Context.active().bus\n",
                "public class Mod { public static Object run() { return g.Context.get().config(7, \"s\") + ' ' + g.Context.get().bus(); } }"));
    }

    @Test
    void someThingsNeedNoReplacement() throws Exception {
        String[] before = {"package g; public class Vertex { public Vertex color(int c) { return this; } public void end() { } public String s() { return \"v\"; } }"};
        String[] after = {"package g; public class Vertex { public String s() { return \"v\"; } }"};
        assertEquals("v", play(before, after, "Vertex.color(int) -> this\nVertex.end() -> nothing\n",
                "public class Mod { public static Object run() { g.Vertex v = new g.Vertex().color(1); v.end(); return v.s(); } }"));
        assertTrue(notes.isEmpty(), notes.toString());
    }

    @Test
    void valuesThatHaveToBeWrapped() throws Exception {
        String[] before = {"package g; public class Effect { }", "package g; public class Entity { public String add(Effect e, int time) { return \"old\"; } public Effect last() { return null; } }"};
        String[] after = {"package g; public class Effect { }", "package g; public class Holder { final Object v; Holder(Object v) { this.v = v; } public Object value() { return v; } }",
                "package g; public class Registry { public Holder wrap(Object v) { return new Holder(v); } }", "package g; public class Registries { public static final Registry EFFECT = new Registry(); }",
                "package g; public class Entity { Holder h; public String add(Holder e, int time) { h = e; return (e.value() instanceof Effect) + \" \" + time; } public Holder last() { return h; } }"};
        String rules = "convert Effect -> Holder: Registries.EFFECT.wrap(Object)\nconvert Holder -> Effect: Holder.value()\n";
        assertEquals("true 5 true", play(before, after, rules, "public class Mod { public static Object run() { g.Entity e = new g.Entity(); g.Effect f = new g.Effect(); return e.add(f, 5) + ' ' + (e.last() == f); } }"));
    }

    @Test
    void callsThatMayBeTurnedDown() throws Exception {
        String[] game = {"package g; public class Bus { public void register(Object o) { throw new IllegalArgumentException(\"not that one\"); } }"};
        assertEquals("on", play(game, game, "guard Bus.register(Object)\n", "public class Mod { public static Object run() { new g.Bus().register(\"x\"); return \"on\"; } }"));
    }

    @Test
    void theRulesThatShipCanBeRead() throws Exception {
        JarSet nothing = new JarSet();
        Rules.parse(Rules.shipped(), nothing.names(), new GameIndex(nothing), new Chain(), nothing.names(), new GameIndex(nothing), new Chain());
    }

    @Test
    void oldLibrariesAreTreatedLikeTheOldGame() throws Exception {
        // The interface was part of an API the mod uses, and the new version of that API does not have it.
        assertEquals("fine", play(new String[] {"package net.fabricmc.fabric.api; public interface Handler { void on(); }", "package net.fabricmc.fabric.api; public class Net { public static void add(Handler h) {} }"},
                new String[] {"package net.fabricmc.fabric.api; public class Net { }"}, "",
                "public class Mod { public static Object run() { net.fabricmc.fabric.api.Net.add(() -> {}); return \"fine\"; } }"));
    }
}
