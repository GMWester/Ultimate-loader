package io.github.gmwester.ultimateloader.translate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;

/** A call in the game took (float, long, boolean) and takes (Ticks, boolean) now, and the method around it takes one thing more. */
class CallHandlersTest extends MixinBench {
    private static final String DRAW = "at = @At(value = \"INVOKE\", target = \"Lg/Painter;draw(FJZ)I\")";

    @BeforeEach
    void painter() {
        oldGame = new String[] {"package g; public class Painter { public int draw(float part, long time, boolean all) { return 1; } }",
                "package g; public class Client { Painter painter; int seen; public void run(String why) { seen = painter.draw(0, 0, true); } }"};
        newGame = new String[] {"package g; public class Ticks { public float part; }",
                "package g; public class Painter { public static Ticks last; public int draw(Ticks ticks, boolean all) { last = ticks; return all ? 2 : 1; } }",
                "package g; public class Client { Painter painter; int seen; public void run(Ticks ticks, String why) { seen = painter.draw(ticks, true); } }"};
    }

    private MethodNode front(String name) {
        return method(node("mod/mixin/A"), name);
    }

    /** Calls what the mod's handler has become, the way the game would. */
    private Object run(String name, Object... arguments) throws Exception {
        Map<String, byte[]> all = new TreeMap<>(Sources.compile(ANNOTATIONS));
        all.putAll(Sources.compile(newGame));
        all.putAll(classes);
        ClassLoader loader = Sources.loader(all);
        Object self = loader.loadClass("mod.mixin.A").getDeclaredConstructor().newInstance();
        for (Method method : self.getClass().getDeclaredMethods()) {
            if (!method.getName().equals(name)) continue;
            method.setAccessible(true);
            Object[] given = new Object[arguments.length];
            for (int i = 0; i < given.length; i++) given[i] = arguments[i] instanceof Class ? make(loader, method.getParameterTypes()[i]) : arguments[i];
            try {
                return method.invoke(self, given);
            } catch (InvocationTargetException e) {
                throw new AssertionError(e.getCause());
            }
        }
        throw new AssertionError(name + " is gone");
    }

    private final List<Object> original = new ArrayList<>();
    private RuntimeException originalFails;

    private Object make(ClassLoader loader, Class<?> type) throws Exception {
        if (!type.isInterface()) return type.getDeclaredConstructor().newInstance();
        return Proxy.newProxyInstance(loader, new Class<?>[] {type}, (proxy, method, arguments) -> {
            original.addAll(Arrays.asList((Object[]) arguments[0]));
            if (originalFails != null) throw originalFails;
            return 40;
        });
    }

    @Test
    void anArgumentIsFoundWhereItIsNow() throws Exception {
        translate(null, IMPORTS + "@Mixin(g.Client.class) public class A { @ModifyArg(method = \"run\", index = 2, " + DRAW + ") public boolean less(boolean all) { return !all; } }");
        AnnotationNode mark = annotation(front("less"), "ModifyArg");
        assertEquals("(Z)Z", front("less").desc);
        assertEquals(1, value(mark, "index"));
        assertEquals("Lg/Painter;draw(Lg/Ticks;Z)I", value((AnnotationNode) value(mark, "at"), "target"));
        assertEquals(false, run("less", true));
        assertEquals(0, notes.count(Notes.Kind.MIXIN));
    }

    @Test
    void aHandlerThatTakesAllArgumentsGetsThoseThatAreLeft() throws Exception {
        translate(null, IMPORTS + "@Mixin(g.Client.class) public class A { @ModifyArg(method = \"run\", index = 2, " + DRAW + ") public boolean less(float part, long time, boolean all) { return !all && part == 0; } }");
        assertEquals("(Lg/Ticks;Z)Z", front("less").desc);
        assertEquals(true, run("less", Object.class, false));
    }

    @Test
    void anArgumentThatIsGoneCannotBeChanged() {
        translate(null, IMPORTS + "@Mixin(g.Client.class) public class A { @ModifyArg(method = \"run\", index = 1, " + DRAW + ") public long later(long time) { return time + 1; } }");
        assertFalse(has(node("mod/mixin/A"), "later"));
        assertEquals(1, notes.count(Notes.Kind.MIXIN));
    }

    @Test
    void aRedirectTakesWhatTheCallTakesNowAndPassesOnTheRest() throws Exception {
        translate(null, IMPORTS + "@Mixin(g.Client.class) public class A { @Redirect(method = \"run\", " + DRAW + ") public int mine(g.Painter p, float part, long time, boolean all, String why) { return p.draw(part, time, all) + why.length(); } }");
        assertEquals("(Lg/Painter;Lg/Ticks;ZLg/Ticks;Ljava/lang/String;)I", front("mine").desc);
        // The mod knows nothing about Ticks, and the game still gets the one it handed over.
        assertEquals(5, run("mine", Object.class, Object.class, true, Object.class, "why"));
    }

    @Test
    void aWrappedCallIsMadeWithTheNewArguments() throws Exception {
        translate(null, IMPORTS + "@Mixin(g.Client.class) public class A { @WrapOperation(method = \"run\", " + DRAW + ") public int more(g.Painter p, float part, long time, boolean all, Operation<Integer> original, @Local String why)"
                + " { return original.call(p, part, time, !all) + why.length(); } }");
        MethodNode front = front("more");
        assertEquals("(Lg/Painter;Lg/Ticks;ZLcom/llamalad7/mixinextras/injector/wrapoperation/Operation;Ljava/lang/String;)I", front.desc);
        assertEquals("Lcom/llamalad7/mixinextras/sugar/Local;", (front.invisibleParameterAnnotations == null ? front.visibleParameterAnnotations : front.invisibleParameterAnnotations)[4].get(0).desc);
        assertEquals(43, run("more", Object.class, Object.class, true, Object.class, "why"));
        assertEquals(3, original.size());
        assertEquals("g.Ticks", original.get(1).getClass().getName());
        assertEquals(false, original.get(2));
    }

    @Test
    void aResultIsStillChanged() throws Exception {
        translate(null, IMPORTS + "@Mixin(g.Client.class) public class A { @ModifyExpressionValue(method = \"run\", " + DRAW + ") public int twice(int result, String why) { return result * 2 + why.length(); }"
                + " @WrapWithCondition(method = \"run\", " + DRAW + ") public boolean may(g.Painter p, float part, long time, boolean all) { return all; } }");
        assertEquals("(ILg/Ticks;Ljava/lang/String;)I", front("twice").desc);
        assertEquals(11, run("twice", 4, Object.class, "why"));
        assertEquals("(Lg/Painter;Lg/Ticks;Z)Z", front("may").desc);
        assertEquals(true, run("may", Object.class, Object.class, true));
    }

    @Test
    void aHandlerThatKeepsFailingIsSwitchedOff() throws Exception {
        translate(null, "package mod; public class Count { public static int n; }",
                IMPORTS + "@Mixin(g.Client.class) public class A { @Inject(method = \"run\", at = @At(\"HEAD\")) public void bad(String why, CallbackInfo ci) { mod.Count.n++; why.length(); }"
                        + " @ModifyArg(method = \"run\", index = 2, " + DRAW + ") public boolean worse(boolean all) { mod.Count.n++; throw new IllegalStateException(); } }");
        Map<String, byte[]> all = new TreeMap<>(Sources.compile(ANNOTATIONS));
        all.putAll(Sources.compile(newGame));
        all.putAll(classes);
        ClassLoader loader = Sources.loader(all);
        Object self = loader.loadClass("mod.mixin.A").getDeclaredConstructor().newInstance();
        java.lang.reflect.Field count = loader.loadClass("mod.Count").getField("n");
        for (Method method : self.getClass().getDeclaredMethods()) {
            if (!method.getName().equals("bad") && !method.getName().equals("worse")) continue;
            count.setInt(null, 0);
            Object last = null;
            for (int i = 0; i < 100; i++) last = method.getName().equals("bad") ? method.invoke(self, null, null, null) : method.invoke(self, true);
            assertEquals(40, count.getInt(null), method.toString());
            if (method.getName().equals("worse")) assertEquals(true, last); // what the game had stays
        }
    }

    @Test
    void aListOfTheHostIsAddedToInsteadOfReplaced() throws Exception {
        oldGame = new String[] {"package g; public class Entry { public final String key; public final int from; public Entry(String key, int from) { this.key = key; this.from = from; } public String toString() { return key + from; } }",
                "package g; public class Loader { public java.util.List load(java.util.List l) { return l; } public java.util.List run() { return load(null); } }"};
        newGame = oldGame;
        unwanted = java.util.Collections.singleton("both mod/mixin/A.all");
        translate(null, IMPORTS + "@Mixin(g.Loader.class) public class A { @ModifyArg(method = \"run\", at = @At(value = \"INVOKE\", target = \"Lg/Loader;load(Ljava/util/List;)Ljava/util/List;\")) public java.util.List all(java.util.List l)"
                + " { return java.util.Arrays.asList(new g.Entry(\"a\", 2), new g.Entry(\"b\", 2)); } }");
        assertNotNull(annotation(front("all"), "ModifyArg"));
        Map<String, byte[]> all = new TreeMap<>(Sources.compile(ANNOTATIONS));
        all.putAll(Sources.compile(newGame));
        all.putAll(classes);
        ClassLoader loader = Sources.loader(all);
        Object a = loader.loadClass("g.Entry").getConstructors()[0].newInstance("a", 1);
        Object c = loader.loadClass("g.Entry").getConstructors()[0].newInstance("c", 1);
        Object self = loader.loadClass("mod.mixin.A").getDeclaredConstructor().newInstance();
        assertEquals("[a1, c1, b2]", self.getClass().getMethod("all", List.class).invoke(self, Arrays.asList(a, c)).toString());
    }

    @Test
    void whenAHandlerFailsTheGameMakesItsCallAnywayButOnlyOnce() throws Exception {
        String takes = "(g.Painter p, float part, long time, boolean all, Operation<Integer> original)";
        translate(null, IMPORTS + "@Mixin(g.Client.class) public class A {"
                + " @WrapOperation(method = \"run\", " + DRAW + ") public int early" + takes + " { return ((Object) null).hashCode(); }"
                + " @WrapOperation(method = \"run\", " + DRAW + ") public int late" + takes + " { Object n = original.call(p, part, time, all); return ((String) n).length(); }"
                + " @WrapOperation(method = \"run\", " + DRAW + ") public int fine" + takes + " { return 1 + original.call(p, part, time, all); }"
                + " @WrapWithCondition(method = \"run\", " + DRAW + ") public boolean maybe(g.Painter p, float part, long time, boolean all) { throw new IllegalStateException(); }"
                + " @ModifyReceiver(method = \"run\", " + DRAW + ") public g.Painter other(g.Painter p, float part, long time, boolean all) { throw new IllegalStateException(); }"
                + " @Redirect(method = \"run\", " + DRAW + ") public int instead(g.Painter p, float part, long time, boolean all) { throw new IllegalStateException(); } }");
        assertEquals(40, run("early", Object.class, Object.class, true, Object.class));
        assertEquals(3, original.size());
        original.clear();
        assertEquals(40, run("late", Object.class, Object.class, true, Object.class));
        assertEquals(3, original.size(), "made once, by the handler itself");
        assertEquals(41, run("fine", Object.class, Object.class, true, Object.class));
        assertEquals(true, run("maybe", Object.class, Object.class, true));
        assertEquals("g.Painter", run("other", Object.class, Object.class, true).getClass().getName());
        assertEquals(2, run("instead", Object.class, Object.class, true)); // Painter.draw says so when all is true
        // What the game's own call throws is for the game to see.
        original.clear();
        originalFails = new IllegalArgumentException("the game's");
        for (String name : new String[] {"early", "late", "fine"}) {
            assertSame(originalFails, assertThrows(AssertionError.class, () -> run(name, Object.class, Object.class, true, Object.class)).getCause());
        }
        assertEquals(9, original.size());
    }

    @Test
    void aRedirectedCallThatMayLeadBackIsNotMadeAgain() throws Exception {
        oldGame = new String[] {"package g; public class Base { public int size() { return 1; } }", "package g; public class Big extends Base { public int size() { return super.size() + 1; } }"};
        newGame = oldGame;
        translate(null, IMPORTS + "@Mixin(g.Big.class) public class A { @Redirect(method = \"size\", at = @At(value = \"INVOKE\", target = \"Lg/Base;size()I\")) public int mine(g.Base b) { throw new IllegalStateException(); } }");
        assertThrows(AssertionError.class, () -> run("mine", Object.class)); // it was super.size(), and b.size() would never end
    }
}
