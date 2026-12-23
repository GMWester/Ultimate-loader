package io.github.gmwester.ultimateloader.translate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.game.ClassSource;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.link.AcrossNames;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Each test has a small old game, a newer one, and a mod made for the old one that has to run on the new one. */
class ClassRewriterTest {
    private String[] oldGame = {};
    private String[] newGame = {};
    private Notes notes;
    private Rewritten result;
    /** The game as the mod's author saw it, when that is more than the old game. */
    private String[] seen;
    private final io.github.gmwester.ultimateloader.game.Added added = new io.github.gmwester.ultimateloader.game.Added();

    private static ClassSource source(Map<String, byte[]> classes) {
        return new ClassSource() {
            @Override
            public byte[] find(String name) {
                return classes.get(name);
            }

            @Override
            public Set<String> names() {
                return classes.keySet();
            }
        };
    }

    /** Translates the mod and calls the static method {@code run} of its class {@code mod.Mod}. */
    private Object play(String... mod) throws Exception {
        Map<String, byte[]> before = Sources.compile(oldGame);
        Map<String, byte[]> after = Sources.compile(newGame);
        Map<String, byte[]> classes = Sources.compile(seen == null ? before : Sources.compile(seen), mod);
        GameIndex from = new GameIndex(source(before));
        GameIndex host = new GameIndex(source(after));
        notes = new Notes();
        result = new ClassRewriter("test", new AcrossNames(before.keySet(), from, after.keySet(), host), from, host, notes).adding(added).rewrite(classes);
        Map<String, byte[]> all = new HashMap<>(after);
        all.putAll(result.classes);
        ClassLoader loader = new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] content = all.get(name.replace('.', '/'));
                if (content == null) throw new ClassNotFoundException(name);
                return defineClass(name, content, 0, content.length);
            }
        };
        for (String name : result.classes.keySet()) Class.forName(name.replace('/', '.'), true, loader); // everything has to load
        try {
            return loader.loadClass("mod.Mod").getMethod("run").invoke(null);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : new Exception(e.getCause());
        }
    }

    @Test
    void movedClassesAreFollowed() throws Exception {
        oldGame = new String[] {"package g; public class Pos { public final int x; public Pos(int x) { this.x = x; } public Pos up() { return new Pos(x + 1); } }"};
        newGame = new String[] {"package g.core; public class Pos { public final int x; public Pos(int x) { this.x = x; } public Pos up() { return new Pos(x + 1); } }"};
        assertEquals(42, play("package mod; public class Mod { static g.Pos p = new g.Pos(41); public static Object run() { g.Pos[] a = {p}; return a[0].up().x; } }"));
        assertTrue(notes.isEmpty(), notes.toString());
    }

    @Test
    void anInterfaceThatIsAClosedClassNowIsOpenedForTheModsOwn() throws Exception {
        oldGame = new String[] {"package g; public interface Reader { String read(); }", "package g; public class Game { public static String use(Reader r) { return r.read(); } }"};
        newGame = new String[] {"package g; public class Reader { private final String how; public Reader(String how) { this.how = how; } public String read() { return how; } }",
                "package g; public class Game { public static String use(Reader r) { return r.read(); } }"};
        String mod = "package mod; public class Mod implements g.Reader { public String read() { return \"mine\"; } public static Object run() { return g.Game.use(new Mod()); } }";
        assertEquals("mine", play(mod));
        assertFalse(result.open.contains("g/Reader"));
        newGame[0] = newGame[0].replace("public class", "public final class");
        assertThrows(IncompatibleClassChangeError.class, () -> play(mod), "nothing opens it in this test");
        assertTrue(result.open.contains("g/Reader"), result.open.toString());
    }

    @Test
    void newArgumentsAreFilledIn() throws Exception {
        oldGame = new String[] {"package g; public class World { public String set(String what, int where) { return what + where; } public static int id(String s) { return s.length(); } }"};
        newGame = new String[] {"package g; public class World { public String set(String what, int where, int flags, World w) { return what + where + flags + (w == null); } public static long id(int salt, String s) { return s.length() + salt; } }"};
        assertEquals("a500true3", play("package mod; public class Mod { public static Object run() { g.World w = new g.World(); return w.set(\"a\", 50) + g.World.id(\"abc\"); } }"));
        assertFalse(notes.isEmpty());
    }

    @Test
    void anOverrideStillOverridesWhenItsArgumentsChanged() throws Exception {
        oldGame = new String[] {"package g; public abstract class Block { public String use(String who, int hand) { return \"base\"; } public String click() { return use(\"steve\", 1); } }"};
        newGame = new String[] {"package g; public abstract class Block { public String use(Object level, String who, int hand) { return \"base\"; } public String click() { return use(null, \"steve\", 1); } }"};
        assertEquals("mod steve1 base", play("package mod; public class Mod extends g.Block { public String use(String who, int hand) { return \"mod \" + who + hand + \" \" + super.use(who, hand); }"
                + " public static Object run() { return new Mod().click(); } }"));
    }

    @Test
    void aMissingMethodDoesNothingInsteadOfCrashing() throws Exception {
        oldGame = new String[] {"package g; public class World { public int light() { return 5; } public void rain(long time, double how) {} public String name() { return \"w\"; } }"};
        newGame = new String[] {"package g; public class World { public String name() { return \"w\"; } }"};
        assertEquals("0w", play("package mod; public class Mod { public static Object run() { g.World w = new g.World(); w.rain(1L, 2.0); return w.light() + w.name(); } }"));
        assertEquals(2, notes.count(Notes.Kind.CALL));
        assertEquals(50, notes.share(), "a new world and its name are there, its light and rain are not");
        assertEquals("About 50% of what it uses of the game is here.", notes.forPlayer().get(0));
    }

    @Test
    void aMissingClassGetsAStandIn() throws Exception {
        oldGame = new String[] {"package g; public class Item { public final int size; public Item(int size) { this.size = size; } public String name() { return \"item\"; } }",
                "package g; public class Sword extends Item { public static final Sword WOOD = new Sword(\"w\", 1); public Sword(String m, int size) { super(size); } public int damage() { return 7; } }"};
        newGame = new String[] {"package g; public class Item { public final int size; public Item(int size) { this.size = size; } public String name() { return \"item\"; } }"};
        assertEquals("item320true", play("package mod; public class Mod extends g.Sword { Mod() { super(\"iron\", 32); }"
                + " public static Object run() { g.Item i = new Mod(); return i.name() + i.size + ((g.Sword) i).damage() + (g.Sword.WOOD == null); } }"));
        assertEquals(1, notes.count(Notes.Kind.CLASS));
    }

    @Test
    void aMissingInterfaceGetsAStandIn() throws Exception {
        oldGame = new String[] {"package g; public interface Ticks { void tick(); }", "package g; public class World { }"};
        newGame = new String[] {"package g; public class World { }"};
        assertEquals(3, play("package mod; public class Mod implements g.Ticks { int n; public void tick() { n += 3; } public static Object run() { Mod m = new Mod(); g.Ticks t = m; t.tick(); return m.n; } }"));
    }

    @Test
    void lambdasForAnInterfaceWhoseShapeChanged() throws Exception {
        oldGame = new String[] {"package g; public interface Factory { String make(int x); }",
                "package g; public class Game { public static String build(Factory f) { return f.make(4); } }"};
        newGame = new String[] {"package g; public interface Factory { String make(String world, int x); }",
                "package g; public class Game { public static String build(Factory f) { return f.make(\"w\", 4); } }"};
        assertEquals("a4b4", play("package mod; public class Mod { static String b(int x) { return \"b\" + x; } public static Object run() { String c = \"a\";"
                + " return g.Game.build(x -> c + x) + g.Game.build(Mod::b); } }"));
    }

    @Test
    void referencesToAMethodWhoseShapeChanged() throws Exception {
        oldGame = new String[] {"package g; public class Pos { int x = 9; public int get() { return x; } public static Pos of(int x) { Pos p = new Pos(); p.x = x; return p; } }"};
        newGame = new String[] {"package g; public class Pos { int x = 9; public long get(int axis) { return x; } public static Pos of(int x, int y) { Pos p = new Pos(); p.x = x; return p; } }"};
        assertEquals(12, play("package mod; import java.util.function.*; public class Mod { public static Object run() { Function<Integer, g.Pos> of = g.Pos::of; ToIntFunction<g.Pos> get = g.Pos::get;"
                + " return get.applyAsInt(of.apply(12)); } }"));
    }

    @Test
    void constructorsWhoseShapeChanged() throws Exception {
        oldGame = new String[] {"package g; public class Id { public final String s; public Id(String space, String path) { s = space + ':' + path; } }",
                "package g; public class Be { public final Object type; public Be(Object type) { this.type = type; } }"};
        newGame = new String[] {"package g; public class Id { public final String s; public Id(String space, String path, boolean checked) { s = space + ':' + path + checked; } }",
                "package g; public class Be { public final Object type; public final Integer pos; public Be(Object type, Integer pos, double d) { this.type = type; this.pos = pos; }"
                        + " public String toString() { return type + \"/\" + pos; } }"};
        assertEquals("a:bfalse T/null c:dfalse", play("package mod; public class Mod extends g.Be { Mod() { super(\"T\"); } public static Object run() { boolean yes = true; Mod m = new Mod();"
                + " return new g.Id(\"a\", yes ? \"b\" : \"x\").s + ' ' + m + ' ' + new g.Id(\"c\", \"d\").s; } }"));
    }

    @Test
    void fieldsThatAreGoneOrChanged() throws Exception {
        oldGame = new String[] {"package g; public class E { public Object world = \"w\"; public int age = 3; public static long seed = 8; public double wide = 1; public float speed = 2; }"};
        newGame = new String[] {"package g; public class E { public String world = \"n\"; public double speed = 2.5; }"};
        assertEquals("n 0 0 2.5", play("package mod; public class Mod { public static Object run() { g.E e = new g.E(); e.age = 5; e.wide = 2; g.E.seed = 9L; return e.world + \" \" + e.age + ' ' + g.E.seed + ' ' + e.speed; } }"));
    }

    @Test
    void classesThatBecameInterfacesAndBack() throws Exception {
        oldGame = new String[] {"package g; public class Text { public String s() { return \"c\"; } public static Text of() { return new Text(); } }",
                "package g; public interface View { String v(); }", "package g; public class V implements View { public String v() { return \"v\"; } }"};
        newGame = new String[] {"package g; public interface Text { String s(); static Text of() { return () -> \"i\"; } }",
                "package g; public abstract class View { public abstract String v(); }", "package g; public class V extends View { public String v() { return \"v\"; } }"};
        assertEquals("iv", play("package mod; public class Mod { public static Object run() { g.View v = new g.V(); return g.Text.of().s() + v.v(); } }"));
    }

    @Test
    void newAbstractMethodsGetAnEmptyBody() throws Exception {
        oldGame = new String[] {"package g; public abstract class Shape { public abstract int a(); public static int all(Shape s) { return s.a(); } }"};
        newGame = new String[] {"package g; public abstract class Shape { public abstract int a(); public abstract int b(); public static int all(Shape s) { return s.a() * 10 + s.b(); } }"};
        assertEquals(20, play("package mod; public class Mod extends g.Shape { public int a() { return 2; } public static Object run() { return g.Shape.all(new Mod()); } }"));
    }

    @Test
    void aMethodThatCannotBeSavedIsEmptiedAndTheRestWorks() throws Exception {
        oldGame = new String[] {"package g; public class A { public static A get() { return new A(); } }", "package g; public class B extends A { public static B make() { return new B(); } }",
                "package g; public class Use { public static String a(A a) { return \"a\"; } }"};
        // B is no longer an A, so handing one over cannot be made to work.
        newGame = new String[] {"package g; public class A { public static A get() { return new A(); } }", "package g; public class B { public static B make() { return new B(); } }",
                "package g; public class Use { public static String a(A a) { return \"a\"; } }"};
        assertEquals("null fine", play("package mod; public class Mod { static String bad() { return g.Use.a(g.B.make()); } public static Object run() { return bad() + \" fine\"; } }"));
        assertEquals(1, notes.count(Notes.Kind.METHOD));
    }

    @Test
    void membersThatWereClosedOffAreListedForOpening() throws Exception {
        oldGame = new String[] {"package g; public class E { public int world = 1; public E() {} public int t() { return 2; } }"};
        newGame = new String[] {"package g; public class E { private int world = 1; private E() {} protected final int t() { return 2; } }"};
        assertThrows(Throwable.class, () -> play("package mod; public class Mod { public static Object run() { g.E e = new g.E(); return e.world + e.t(); } }"));
        assertEquals("[g/E.<init>()V, g/E.t()I, g/E.world]", new java.util.TreeSet<>(result.open).toString());
    }

    @Test
    void aFailureInsideTheModDoesNotReachTheGame() throws Exception {
        oldGame = newGame = new String[] {"package g; public interface Tick { int tick(int n); }", "package g; public class Item { public int use(int n) { return n * 2; } }",
                "package g; public class Game { public static String run(Tick t, Item i) { return t.tick(1) + \" \" + i.use(4); } }",
                "package g; public class Stop extends RuntimeException { }"};
        assertEquals("0 8", play("package mod; public class Mod extends g.Item { static String s; public int use(int n) { return s.length(); }"
                + " public static Object run() { return g.Game.run(n -> s.length(), new Mod()); } }"));
        // Exceptions the game defines itself are how some of it talks to its callers.
        assertThrows(RuntimeException.class, () -> play("package mod; public class Mod { public static Object run() { return g.Game.run(n -> { throw new g.Stop(); }, new g.Item()); } }"));
    }

    @Test
    void aCallThatFailsForLackOfAnArgumentDoesNothing() throws Exception {
        oldGame = new String[] {"package g; public class Store { public String load(String name) { return name; } }"};
        newGame = new String[] {"package g; public class Store { public static class Type { int id; } public String load(Type type, String name) { return name + type.id; } }"};
        assertEquals("null after", play("package mod; public class Mod { public static Object run() { return new g.Store().load(\"x\") + \" after\"; } }"));
    }

    @Test
    void aConstructorHandedToTheGameStaysOne() throws Exception {
        oldGame = new String[] {"package g; public interface Reader { Object read(String s); }", "package g; public class Game { public static Object load(Reader r) { return r.read(\"x\"); } }"};
        newGame = oldGame;
        assertEquals("x!", play("package mod; public class Mod { final String s; Mod(String s) { this.s = s + '!'; } public String toString() { return s; }"
                + " public static Object run() { return g.Game.load(Mod::new).toString(); } }"));
    }

    @Test
    void listsAndArraysTurnIntoEachOther() throws Exception {
        oldGame = new String[] {"package g; import java.util.*; public class Loot { public String[] pools = {\"a\", \"b\"}; public List<String> names() { return null; } public String first() { return null; } public Optional<String> last() { return null; } }"};
        newGame = new String[] {"package g; import java.util.*; public class Loot { public List<String> pools = Arrays.asList(\"a\", \"b\"); public String[] names() { return new String[] {\"c\"}; }"
                + " public Optional<String> first() { return Optional.of(\"d\"); } public String last() { return null; } }"};
        assertEquals("2b[c]dfalse", play("package mod; public class Mod { public static Object run() { g.Loot l = new g.Loot(); return l.pools.length + l.pools[1] + l.names() + l.first() + l.last().isPresent(); } }"));
    }

    @Test
    void aFailureInSomethingLeftToJavaDoesNotReachTheGameEither() throws Exception {
        oldGame = newGame = new String[] {"package g; public class Game { }"};
        assertEquals("on", play("package mod; import java.util.concurrent.*; public class Mod { static void fail(Object o) { o.toString(); } public static Object run() {"
                + " CompletableFuture.completedFuture(1).thenAccept(x -> fail(null)).join(); CompletableFuture.runAsync(() -> fail(null), Runnable::run).join(); return \"on\"; } }"));
    }

    @Test
    void handlersOfEventsThatAreGoneAreNotRegistered() throws Exception {
        String bus = "package net.neoforged.bus.api; import java.lang.annotation.*; @Retention(RetentionPolicy.RUNTIME) public @interface SubscribeEvent { }";
        String auto = "package net.neoforged.fml.common; import java.lang.annotation.*; @Retention(RetentionPolicy.RUNTIME) public @interface EventBusSubscriber { }";
        oldGame = new String[] {bus, auto, "package g; public class Tick { }", "package g; public class Hurt { }", "package g; public class Base { }"};
        newGame = new String[] {bus, auto, "package g; public class Tick { }", "package g; public abstract class Base { }"};
        String count = "static String count(Class<?> c) { int n = 0; for (java.lang.reflect.Method m : c.getDeclaredMethods()) if (m.isAnnotationPresent(net.neoforged.bus.api.SubscribeEvent.class)) n++;"
                + " return n + \" \" + c.isAnnotationPresent(net.neoforged.fml.common.EventBusSubscriber.class); }";
        // NeoForge turns the whole class down for one handler of an event that cannot happen.
        assertEquals("1 true, 0 false", play("package mod; @net.neoforged.fml.common.EventBusSubscriber public class Mod { " + count
                        + " @net.neoforged.bus.api.SubscribeEvent public static void a(g.Tick t) {} @net.neoforged.bus.api.SubscribeEvent public static void b(g.Hurt t) {} @net.neoforged.bus.api.SubscribeEvent public static void c(g.Base t) {}"
                        + " public static Object run() { return count(Mod.class) + \", \" + count(Other.class); } }",
                "package mod; @net.neoforged.fml.common.EventBusSubscriber public class Other { @net.neoforged.bus.api.SubscribeEvent public static void b(g.Hurt t) {} }"));
    }

    @Test
    void whatIsGoneGivesSomethingEmpty() throws Exception {
        String gone = " public static List<String> list() { return null; } public Set<String> set() { return null; } public static Map<String, String> map() { return null; } public static Optional<String> maybe() { return null; }"
                + " public static String text() { return null; } public static Integer number() { return null; } public static java.util.stream.Stream<String> stream() { return null; }"
                + " public static java.util.concurrent.CompletableFuture<String> later() { return null; } public static Game game() { return null; }";
        oldGame = new String[] {"package g; import java.util.*; public class Game { public static List<String> names; " + gone + " }"};
        newGame = new String[] {"package g; public class Game { }"};
        assertEquals("[] [] {} Optional.empty '' 0 0 null null []", play("package mod; import java.util.*; import g.Game; public class Mod { public static Object run() { List<String> own = Game.list(); own.add(\"a\"); own.remove(0);"
                + " return own + \" \" + new Game().set() + \" \" + Game.map() + \" \" + Game.maybe() + \" '\" + Game.text() + \"' \" + (Game.number() + 0) + \" \" + Game.stream().count() + \" \" + Game.later().join() + \" \" + Game.game() + \" \" + Game.names; } }"));
    }

    /** Forge did not mind any of this. */
    @Test
    void classesThatListenToNothingAreNotRegistered() throws Exception {
        String bus = "package net.neoforged.bus.api; import java.lang.annotation.*; @Retention(RetentionPolicy.RUNTIME) public @interface SubscribeEvent { }";
        String auto = "package net.neoforged.fml.common; import java.lang.annotation.*; @Retention(RetentionPolicy.RUNTIME) public @interface EventBusSubscriber { }";
        oldGame = newGame = new String[] {bus, auto, "package g; public class Tick { }"};
        String mark = "package mod; @net.neoforged.fml.common.EventBusSubscriber public class ";
        String on = " @net.neoforged.bus.api.SubscribeEvent ";
        assertEquals("0 false, 0 false, 1 true, 1 true", play("package mod; public class Mod { static String count(Class<?> c) { int n = 0; for (java.lang.reflect.Method m : c.getDeclaredMethods()) if (m.isAnnotationPresent(net.neoforged.bus.api.SubscribeEvent.class)) n++;"
                        + " return n + \" \" + c.isAnnotationPresent(net.neoforged.fml.common.EventBusSubscriber.class); }"
                        + " public static Object run() { return count(Empty.class) + \", \" + count(Wrong.class) + \", \" + count(Mixed.class) + \", \" + count(Single.class); } }",
                mark + "Empty { }", mark + "Wrong {" + on + "public void a(g.Tick t) { } }",
                mark + "Mixed {" + on + "public static void a(g.Tick t) { }" + on + "public void b(g.Tick t) { }" + on + "private static void c(g.Tick t) { } }",
                mark + "Single { public static final Single INSTANCE = new Single();" + on + "public void a(g.Tick t) { } }"));
    }

    @Test
    void idsInTextsAreFollowed() {
        Map<String, byte[]> game = Sources.compile("package net.minecraft; public class World { public int f_12_; public void method_34() {} }");
        GameIndex index = new GameIndex(source(game));
        io.github.gmwester.ultimateloader.link.NameMap names = new io.github.gmwester.ultimateloader.link.NameMap() {
            @Override
            public String cls(String name) {
                return name;
            }

            @Override
            public io.github.gmwester.ultimateloader.link.Target method(String owner, String name, String desc) {
                return new io.github.gmwester.ultimateloader.link.Target(owner, "tick", desc);
            }

            @Override
            public io.github.gmwester.ultimateloader.link.Target field(String owner, String name, String desc) {
                return new io.github.gmwester.ultimateloader.link.Target(owner, "time", desc);
            }
        };
        byte[] mod = new ClassRewriter("t", names, index, index, new Notes()).rewrite(
                Sources.compile("public class Mod { String[] all = {\"f_12_\", \"method_34\", \"field_99\", \"the f_12_\"}; }")).classes.get("Mod");
        java.util.List<Object> texts = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(mod).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitLdcInsn(Object value) {
                        texts.add(value);
                    }
                };
            }
        }, 0);
        assertEquals("[time, tick, field_99, the f_12_]", texts.toString());
    }

    @Test
    void whatMixinsAddToTheGameIsCalledRightThere() throws Exception {
        String extra = "package mod; public interface Extra { default int extra(int more) { return 5 + more; } }";
        oldGame = new String[] {"package g; public class Pos { public int y() { return 1; } }"};
        seen = new String[] {extra, "package g; public class Pos implements mod.Extra { public int y() { return 1; } public int theirs() { return 0; } }"};
        newGame = new String[] {"package g.core; public class Pos { public int y() { return 1; } }"};
        added.give("g/Pos", "mod/Extra");
        String mod = "package mod; public class Mod { public static Object run() { return \"\" + call(new g.Pos()); } static int call(g.Pos p) { return p.extra(2) + p.y(); } }";
        // No mixin runs in this test, so the call fails. What matters is that it is still there.
        assertThrows(Exception.class, () -> play(mod, extra));
        assertEquals(0, notes.count(Notes.Kind.CALL), notes.details().toString());
        added.give("g/Pos", "some/other/ModsInterface");
        assertThrows(Exception.class, () -> play("package mod; public class Mod { public static Object run() { return new g.Pos().theirs(); } }", extra));
        assertEquals(0, notes.count(Notes.Kind.CALL), notes.details().toString()); // the other mod may well have it
    }

    @Test
    void aLoadersClassThatNobodyKnowsGetsAStandIn() throws Exception {
        oldGame = new String[] {"package net.neoforged.fml; public class Mods { public static String all() { return \"all\"; } }"};
        seen = new String[] {oldGame[0], "package net.neoforged.fml; public class Display { public Display(String s) { } public String text() { return \"t\"; } }",
                "package other.mod; public class Api { public static int two() { return 2; } }"};
        newGame = oldGame;
        assertEquals("all", play("package mod; public class Mod { public static Object run() { return net.neoforged.fml.Mods.all() + new net.neoforged.fml.Display(\"x\").text(); } }"));
        // Other mods are not the loader's business. They may be there or not, and mods look first.
        assertThrows(Exception.class, () -> play("package mod; public class Mod { public static Object run() { return other.mod.Api.two(); } }"));
    }
}
