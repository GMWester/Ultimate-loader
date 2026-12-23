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
    private java.util.Set<String> open;
    /** A class the host does not have when the mod runs. */
    private String hidden;

    private Object play(String[] oldGame, String[] newGame, String rules, String mod) throws Exception {
        return play(oldGame, newGame, rules, mod, new Shims(new HashMap<>()));
    }

    private Object play(String[] oldGame, String[] newGame, String rules, String mod, Shims shims) throws Exception {
        Map<String, byte[]> before = Sources.compile(oldGame);
        Map<String, byte[]> after = Sources.compile(newGame);
        JarSet oldJar = new JarSet(Jars.write(dir.resolve("old.jar"), Sources.entries(before)));
        JarSet newJar = new JarSet(Jars.write(dir.resolve("new.jar"), Sources.entries(after)));
        GameIndex from = new GameIndex(oldJar);
        GameIndex host = new GameIndex(newJar);
        Rules parsed = Rules.parse(rules, shims, oldJar.names(), from, new Chain(), newJar.names(), host, new Chain());
        Map<String, byte[]> all = new HashMap<>(after);
        Rewritten rewritten = new ClassRewriter("t", new AcrossNames(oldJar.names(), from, newJar.names(), host), from, host, notes = new Notes()).rules(parsed)
                .rewrite(Sources.compile(before, mod));
        all.putAll(rewritten.classes);
        all.remove(hidden);
        open = rewritten.open;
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
    void whatOnlyKeptItsNameCanBeReplacedAnyway() throws Exception {
        String[] before = {"package g; public class Writer implements java.util.function.Supplier<String> { public String get() { return \"json\"; } }"};
        String[] after = {"package g; public class Writer { }", "package g; public class Other implements java.util.function.Supplier<String> { public String get() { return \"new\"; } }"};
        String mod = "public class Mod { public static Object run() throws Exception { Object w = new g.Writer(); return w instanceof java.util.function.Supplier ? ((java.util.function.Supplier<?>) w).get() : \"nothing\"; } }";
        assertEquals("nothing", play(before, after, "class! Writer -> Other", mod), "one of the same name in the same place is taken for the same");
        assertEquals("new", play(before, after, "class! Writer(Supplier) -> Other", mod));
        assertEquals("json", play(before, new String[] {before[0], after[1]}, "class! Writer(Supplier) -> Other", mod), "here it still is what it was");
    }

    @Test
    void methodsThatBecomeTheSameAreOne() throws Exception {
        String[] before = {"package g; public class Mine { }", "package g; public class Theirs { }"};
        String[] after = {"package g; public class Theirs { }"};
        for (String order : new String[] {"public static String of(g.Mine m) { return \"mine\"; } public static String of(g.Theirs t) { return \"theirs\"; }",
                "public static String of(g.Theirs t) { return \"theirs\"; } public static String of(g.Mine m) { return \"mine\"; }"}) {
            assertEquals("theirs theirs", play(before, after, "class Mine -> Theirs\n", "public class Mod { " + order + " public static Object run() { return of(new g.Mine()) + ' ' + of(new g.Theirs()); } }"));
        }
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
    void helpersWithLogicOfTheirOwn() throws Exception {
        String[] before = {"package g; public class Tag { public String s = \"\"; }", "package g; public class Stack { public Tag getTag() { return null; } public Tag make() { return null; } }"};
        String[] after = {"package g; public class Tag { public String s = \"\"; }", "package g; public class Data { private Tag tag; public Data(Tag t) { tag = t; } }",
                "package g; public class Stack { private Object data; public Object get() { return data; } public void set(Object d) { data = d; } }"};
        // Written against a sketch of the game in which nothing is closed.
        Map<String, byte[]> sketch = Sources.compile(after[0], after[1].replace("private", "public"), after[2]);
        String place = "package io.github.gmwester.ultimateloader.shims; ";
        Shims shims = new Shims(Sources.compile(sketch, place + "public class Tags { public static g.Tag get(g.Stack s) { return s.get() == null ? null : ((g.Data) s.get()).tag; }"
                        + " public static g.Tag make(g.Stack s) { if (get(s) == null) s.set(new g.Data(new g.Tag())); return Other.same(get(s)); } }",
                place + "class Other { static g.Tag same(g.Tag t) { return t; } }"));
        String rules = "Stack.getTag() -> shims/Tags.get(Stack)\nStack.make() -> shims/Tags.make(Stack)\n";
        String mod = "public class Mod { public static Object run() { g.Stack s = new g.Stack(); boolean none = s.getTag() == null; s.make().s = \"kept\"; return none + s.getTag().s; } }";
        // The field is closed, and the loader would open it. Here nobody does, so it has to be public to run.
        assertThrows(java.lang.reflect.InvocationTargetException.class, () -> play(before, after, rules, mod, shims));
        assertTrue(open.contains("g/Data.tag"), open.toString());
        assertEquals("truekept", play(before, new String[] {after[0], after[1].replace("private", "public"), after[2]}, rules, mod, shims));
        // In a game without the class the helper needs, the call is simply lost.
        assertEquals("true-", play(before, new String[] {after[0], "package g; public class Stack { }"}, rules,
                "public class Mod { public static Object run() { g.Stack s = new g.Stack(); return (s.getTag() == null) + \"-\"; } }", shims));
    }

    @Test
    void aHelperCanBeOfTheGamesOwnKind() throws Exception {
        // The host runs with other names than Mojang's, and the helper takes the place of one of its methods.
        String[] before = {"package g; public class Pen { public static Pen shared() { return null; } public Pen draw(int n) { return this; } public String end() { return null; } }"};
        String[] mojang = {"package g; public class Pen { protected String line = \"\"; public Pen draw(int n) { line += n; return this; } public String line() { return line; } public static String use(Pen p) { return p.draw(5).line(); } }"};
        String[] host = {mojang[0].replace("draw", "m_1_").replace("line()", "m_2_()").replace("line", "f_3_").replace("use", "m_4_")};
        String place = "package io.github.gmwester.ultimateloader.shims; ";
        Shims shims = new Shims(Sources.compile(Sources.compile(mojang), place + "public class Again extends g.Pen { static Again one = new Again(); public static g.Pen shared() { return one; }"
                + " @Override public g.Pen draw(int n) { super.draw(n * 2); return this; } public static String end(g.Pen p) { return g.Pen.use(p) + p.line(); } }"));
        Map<String, byte[]> old = Sources.compile(before);
        Map<String, byte[]> now = Sources.compile(host);
        GameIndex from = new GameIndex(new JarSet(Jars.write(dir.resolve("o.jar"), Sources.entries(old))));
        GameIndex to = new GameIndex(new JarSet(Jars.write(dir.resolve("n.jar"), Sources.entries(now))));
        GameIndex known = new GameIndex(new JarSet(Jars.write(dir.resolve("m.jar"), Sources.entries(Sources.compile(mojang)))));
        io.github.gmwester.ultimateloader.link.NameMap names = new io.github.gmwester.ultimateloader.link.NameMap() {
            @Override
            public String cls(String name) {
                return name;
            }

            @Override
            public io.github.gmwester.ultimateloader.link.Target field(String owner, String name, String desc) {
                return new io.github.gmwester.ultimateloader.link.Target(owner, name, desc);
            }

            @Override
            public io.github.gmwester.ultimateloader.link.Target method(String owner, String name, String desc) {
                String there = name.equals("draw") ? "m_1_" : name.equals("line") ? "m_2_" : name.equals("use") ? "m_4_" : name;
                return new io.github.gmwester.ultimateloader.link.Target(owner, there, desc);
            }
        };
        Rules rules = Rules.parse("Pen.shared() -> shims/Again.shared\nPen.end() -> shims/Again.end(Pen)\n", shims, old.keySet(), from, new Chain(), now.keySet(), known, names);
        Map<String, byte[]> all = new HashMap<>(now);
        all.putAll(new ClassRewriter("t", names, from, to, new Notes()).rules(rules).rewrite(
                Sources.compile(old, "public class Mod { public static Object run() { g.Pen p = g.Pen.shared(); p.draw(1); return p.end(); } }")).classes);
        assertEquals("210210", Sources.loader(all).loadClass("Mod").getMethod("run").invoke(null));
    }

    @Test
    void helpersFollowClassesThatWereOnlyRenamedOrMoved() throws Exception {
        String[] before = {"package net.minecraft.a; public class ResourceLocation { public ResourceLocation(String s) { } }", "package net.minecraft.a; public class Util { public static String old(ResourceLocation r) { return null; } }"};
        String[] after = {"package net.minecraft.b; public class Identifier { public String text; public Identifier(String s) { text = s; } }",
                "package net.minecraft.b; public class Util { public interface Job { String go(Identifier i); } public static String run(Job j, Identifier i) { return j.go(i); } }"};
        // Written with the old name and in the old package.
        Map<String, byte[]> sketch = Sources.compile(after[0].replace("Identifier", "ResourceLocation").replace("minecraft.b", "minecraft.a"), after[1].replace("Identifier", "ResourceLocation").replace("minecraft.b", "minecraft.a"));
        Shims shims = new Shims(Sources.compile(sketch, "package io.github.gmwester.ultimateloader.shims; import net.minecraft.a.*; public class Names { public static String now(ResourceLocation r) { return Util.run(x -> x.text + \"!\", r); } }"));
        assertEquals("a!", play(before, after, "class ResourceLocation -> Identifier\nnew ResourceLocation(String) -> new Identifier(String)\nnet/minecraft/a/Util.old(ResourceLocation) -> shims/Names.now(ResourceLocation)\n",
                "import net.minecraft.a.*; public class Mod { public static Object run() { return Util.old(new ResourceLocation(\"a\")); } }", shims));
    }

    @Test
    void aClassCanBeReplacedAlthoughTheHostHasOneOfThatName() throws Exception {
        String[] before = {"package a; public class Post { public static Post ALL = new Post(); public Post with(String s) { return this; } public Object send(int n) { return null; } }"};
        String[] after = {"package b; public class Post { public static void toAll(String s) { } }"};
        Shims shims = new Shims(Sources.compile("package io.github.gmwester.ultimateloader.shims; public class Post { public static Post ALL = new Post(); String s; public Post with(String s) { this.s = s; return this; }"
                + " public void send(int n) { s += n; } public void send(String t) { } public String toString() { return s; } }"));
        // What it gives back has changed as well, and there are two of that name.
        assertEquals("x7", play(before, after, "class! a/Post -> shims/Post\n",
                "public class Mod { public static Object run() { a.Post p = a.Post.ALL.with(\"x\"); p.send(7); return p.toString(); } }", shims));
    }

    @Test
    void theGamesOwnClassIsMeantWhenALibraryHasOneOfTheSameName() throws Exception {
        String library = "package lib; public class Text { public static String of(String s) { return \"library\"; } }";
        assertEquals("game", play(new String[] {"package net.minecraft.a; public class Old { public static int N = 1; public static String of(String s) { return s; } }", library},
                new String[] {"package net.minecraft.a; public class Text { public static int M = 2; public static String of(String s) { return \"game\"; } }", library}, "Old.of(String) -> Text.of(String)\nOld.N -> Text.M\n",
                "public class Mod { public static Object run() { return net.minecraft.a.Old.N == 2 ? net.minecraft.a.Old.of(\"\") : null; } }"));
    }

    @Test
    void wholeClassesAndNewDuties() throws Exception {
        String[] before = {"package g; public class Lazy { public static Lazy of(java.util.function.Supplier s) { return null; } public Object get() { return null; } }",
                "package g; public interface Recipe { String json(); }", "package g; public class Game { public static String use(Recipe r) { return r.json(); } }"};
        String[] after = {"package g; public interface Recipe { String codec(int n); }", "package g; public class Game { public static String use(Recipe r) { return r.codec(3); } }"};
        String place = "package io.github.gmwester.ultimateloader.shims; ";
        Shims shims = new Shims(Sources.compile(Sources.compile(after), place + "public class Lazy { java.util.function.Supplier s; public static Lazy of(java.util.function.Supplier s) { Lazy l = new Lazy(); l.s = s; return l; } public Object get() { return s.get(); } }",
                place + "public class Recipes { public static String codec(g.Recipe r, int n) { try { return n + (String) r.getClass().getMethod(\"json\").invoke(r); } catch (Exception e) { return e.toString(); } } }"));
        assertEquals("7 3j", play(before, after, "class g/Lazy -> shims/Lazy\nimplement Recipe.codec(int) -> shims/Recipes.codec(Recipe, int)\n",
                "public class Mod implements g.Recipe { static g.Lazy l = g.Lazy.of(() -> 7); public String json() { return \"j\"; } public static Object run() { return l.get() + \" \" + g.Game.use(new Mod()); } }", shims));
    }

    @Test
    void whatTheGameCallsNowReachesWhatTheModWrote() throws Exception {
        String[] before = {"package g; public class Hand { }", "package g; public class Block { public String use(String who, Hand hand) { return \"none\"; } public String click() { return use(\"w\", null); } }"};
        String[] after = {"package g; public class Hand { public static final Hand MAIN = new Hand(); }",
                "package g; public class Block { public String useWithout(String who, int face) { return \"parent\"; } public String click() { return useWithout(\"w\", 4); } }"};
        String rule = "override Block.use(String, Hand) <- Block.useWithout(String, int) with Hand.MAIN\n";
        assertEquals("w true", play(before, after, rule, "public class Mod extends g.Block { public String use(String who, g.Hand hand) { return who + ' ' + (hand != null); } public static Object run() { return new Mod().click(); } }"));
        assertEquals("parent", play(before, after, rule, "public class Mod extends g.Block { public String use(String who, g.Hand hand) { return super.use(who, hand); } public static Object run() { return new Mod().click(); } }"));
    }

    @Test
    void whatTheGameHandsOverIsThereWhenTheGameWantsIt() throws Exception {
        String[] before = {"package g; public class Lookup { }", "package g; public class Stack { public String save(String into) { return into; } }",
                "package g; public abstract class Data { public abstract String save(String into); public String store() { return save(\"d\"); } }"};
        String[] after = {"package g; public class Lookup { public static final Lookup ANY = new Lookup(); }", "package g; public class Stack { public String save(String into, Lookup l) { return into + (l == null ? \" none\" : l == Lookup.ANY ? \" any\" : \" given\"); } }",
                "package g; public abstract class Data { public abstract String save(String into, Lookup l); public String store() { return save(\"d\", new Lookup()); } }"};
        String mod = "public class Mod extends g.Data { public String save(String into) { return new g.Stack().save(into); } public static Object run() { return new Mod().store() + ',' + new g.Stack().save(\"e\"); } }";
        assertEquals("d given,e none", play(before, after, "", mod));
        assertEquals("d given,e any", play(before, after, "default Lookup -> Lookup.ANY\n", mod));
    }

    @Test
    void librariesAreNamedInFull() throws Exception {
        String[] before = {"package lib; public class Result { public String get() { return \"g\"; } }", "package g; public class G { }"};
        String[] after = {"package lib; public class Result { public String result() { return \"r\"; } }", "package g; public class G { }"};
        assertEquals("r", play(before, after, "raw lib/Result.get()Ljava/lang/String; -> Result.result()\n", "public class Mod { public static Object run() { return new lib.Result().get(); } }"));
    }

    @Test
    void theRulesThatShipCanBeRead() throws Exception {
        JarSet nothing = new JarSet();
        Rules.parse(Rules.shipped(), Shims.shipped(), nothing.names(), new GameIndex(nothing), new Chain(), nothing.names(), new GameIndex(nothing), new Chain());
    }

    @Test
    void oldLibrariesAreTreatedLikeTheOldGame() throws Exception {
        // The interface was part of an API the mod uses, and the new version of that API does not have it.
        assertEquals("fine", play(new String[] {"package net.fabricmc.fabric.api; public interface Handler { void on(); }", "package net.fabricmc.fabric.api; public class Net { public static void add(Handler h) {} }"},
                new String[] {"package net.fabricmc.fabric.api; public class Net { }"}, "",
                "public class Mod { public static Object run() { net.fabricmc.fabric.api.Net.add(() -> {}); return \"fine\"; } }"));
    }

    @Test
    void whatIsGoneCanHaveADefault() throws Exception {
        assertEquals("quietquiet", play(new String[] {"package g; public class Event { public String s = \"old\"; }", "package g; public class Gone { public static Event E = new Event(); }",
                        "package g; public class Here { public static Event E = new Event(); public static String S = \"s\"; }"},
                new String[] {"package g; public class Event { public String s; public static Event quiet() { Event e = new Event(); e.s = \"quiet\"; return e; } }", "package g; public class Here { }"},
                "default Event -> Event.quiet()\n", "public class Mod { public static Object run() { return g.Gone.E.s + g.Here.E.s + g.Here.S; } }"));
    }

    @Test
    void aModThatOnlyRefusesOtherVersionsIsNotAsked() throws Exception {
        String[] game = {"package g; public class A { public static int one() { return 1; } }"};
        assertEquals("fine", play(game, game, "skip Mod.check\n", "public class Mod { static Object check(int n) { if (n == 1) throw new IllegalStateException(\"unsupported\"); return n; }"
                + " public static Object run() { return check(g.A.one()) == null ? \"fine\" : \"asked\"; } }"));
    }

    @Test
    void helpersDoNotMakeJavaLookForClassesOfTheOtherSide() throws Exception {
        // A class that mentions something only the client has still loads on a server, as long as Java need not know what it is.
        String[] before = {"package g; public class Being { }", "package g; public class Self extends Being { public String name() { return \"n\"; } }", "package g; public class Client { public static Self self; }"};
        String[] after = {"package g; public class Being { }", "package g; public class Self extends Being { }", "package g; public class Client { public static Self self; }",
                "package g; public class Names { public static String of(Being b) { return \"now\"; } }"};
        String mod = "public class Mod { static String client() { return g.Client.self.name(); } public static Object run() { return \"server\"; } }";
        hidden = "g/Self";
        assertEquals("server", play(before, after, "Self.name() -> Names.of(Being)\n", mod));
    }

    @Test
    void callsToWhatIsAboveFollowTheRulesToo() throws Exception {
        String[] before = {"package g; public class Graphics { public String log = \"\"; }",
                "package g; public class Screen { public void render(Graphics g, int x, int y, float part) { g.log += \"buttons\"; } public static void show(Screen s, Graphics g) { s.render(g, 1, 2, 3F); } }"};
        String[] after = {"package g; public class Extractor { public String log = \"\"; public int mouseX() { return 7; } public int mouseY() { return 8; } }",
                "package g; public class Time { public static float now() { return 0.5F; } }",
                "package g; public class Screen { public void extract(Extractor g) { g.log += \"buttons\"; } public static void show(Screen s, Extractor g) { s.extract(g); } }"};
        String rules = "class Graphics -> Extractor\nScreen.render(Graphics, int, int, float) -> Screen.extract\n"
                + "override Screen.render(Graphics, int, int, float) <- Screen.extract(Extractor) with Extractor.mouseX() with Extractor.mouseY() with Time.now()\n";
        String mod = "public class Mod extends g.Screen { public void render(g.Graphics g, int x, int y, float part) { g.log += \"mine \" + x + ' ' + y + ' ' + part + ' '; super.render(g, x, y, part); }"
                + " public static Object run() { g.Graphics g = new g.Graphics(); show(new Mod(), g); return g.log; } }";
        assertEquals("mine 7 8 0.5 buttons", play(before, after, rules, mod));
        assertEquals(0, notes.count(Notes.Kind.CALL), notes.details().toString());
    }
}
