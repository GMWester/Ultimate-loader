package io.github.gmwester.ultimateloader.translate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;

/** Another loader compiled the game anew and put calls of its own into it. */
class MovedPlacesTest extends MixinBench {
    private static final String SCREEN = "package g; public class Screen { public boolean press(int key) { return key > 0; } public void draw() {} public void tick() {} }";

    @BeforeEach
    void client() {
        oldGame = new String[] {SCREEN,
                "package g; public class Client { Screen screen; int n; public Client() { } public void start() {} public void stop() {} public void idle() {}"
                        + " public void key(int k) { start(); screen.press(k); stop(); screen.tick(); }"
                        + " public void draw() { start(); screen.draw(); stop(); } }"};
        newGame = new String[] {SCREEN, "package loader; public class Hooks { public static boolean onPress(g.Screen s, int key) { return s.press(key); } public static void onDraw(g.Screen s, float f) { s.draw(); } public static void other() {} }",
                "package g; public class Client { Screen screen; int n; public Client() { } public void start() {} public void stop() {} public void idle() {}"
                        + " public void key(int k) { start(); loader.Hooks.onPress(screen, k); stop(); }"
                        + " public void draw() { start(); loader.Hooks.other(); loader.Hooks.onDraw(screen, 1F); stop(); } }"};
    }

    private AnnotationNode at(String handler, String kind) {
        Object at = value(annotation(method(node("mod/mixin/A"), handler), kind), "at");
        return (AnnotationNode) (at instanceof List ? ((List<?>) at).get(0) : at);
    }

    @Test
    void aLoadersOwnCallInTheSamePlaceIsFound() {
        translate(null, IMPORTS + "@Mixin(g.Client.class) public class A {"
                + " @Inject(method = \"key\", at = @At(value = \"INVOKE\", target = \"Lg/Screen;press(I)Z\")) private void before(int k, CallbackInfo ci) { }"
                + " @Redirect(method = \"key\", at = @At(value = \"INVOKE\", target = \"Lg/Screen;press(I)Z\")) private boolean mine(g.Screen s, int k) { return !s.press(k); }"
                + " @WrapOperation(method = \"key\", at = @At(value = \"INVOKE\", target = \"Lg/Screen;press(I)Z\")) private boolean more(g.Screen s, int k, Operation<Boolean> original) { return original.call(s, k + 1); }"
                + " @Inject(method = \"draw\", at = @At(value = \"INVOKE\", target = \"Lg/Screen;draw()V\", shift = At.Shift.AFTER)) private void after(CallbackInfo ci) { }"
                + " @Redirect(method = \"draw\", at = @At(value = \"INVOKE\", target = \"Lg/Screen;draw()V\")) private void no(g.Screen s) { } }");
        for (String[] each : new String[][] {{"before", "Inject"}, {"mine", "Redirect"}, {"more", "WrapOperation"}}) {
            assertEquals("Lloader/Hooks;onPress(Lg/Screen;I)Z", value(at(each[0], each[1]), "target"), each[0]);
        }
        assertEquals("Lloader/Hooks;onDraw(Lg/Screen;F)V", value(at("after", "Inject"), "target"));
        assertEquals("AFTER", ((String[]) value(at("after", "Inject"), "shift"))[1]);
        assertFalse(has(node("mod/mixin/A"), "no"), "a redirect has to take exactly what the call takes");
    }

    @Test
    void whenACallIsGoneItsNeighboursTellWhereItWas() {
        translate(null, IMPORTS + "@Mixin(g.Client.class) public class A {"
                + " @Inject(method = \"key\", at = @At(value = \"INVOKE\", target = \"Lg/Screen;tick()V\")) private void ticks(int k, CallbackInfo ci) { } }");
        assertEquals("Lg/Client;stop()V", value(at("ticks", "Inject"), "target"));
        assertEquals("AFTER", ((String[]) value(at("ticks", "Inject"), "shift"))[1]);
    }

    @Test
    void lambdasAreKnownByWhatTheyDo() {
        oldGame = new String[] {"package g; public class Game { public void a() {} public void b() {} public void run() { Runnable x = () -> a(); Runnable y = () -> b(); } }"};
        newGame = new String[] {"package g; public class Game { public void a() {} public void b() {} public void extra() {} public void run() { Runnable n = () -> extra(); Runnable x = () -> a(); Runnable y = () -> b(); } }"};
        translate(null, IMPORTS + "@Mixin(g.Game.class) public class A {"
                + " @Inject(method = \"lambda$run$0\", at = @At(\"HEAD\")) private void first(CallbackInfo ci) { }"
                + " @Inject(method = \"lambda$run$1()V\", at = @At(\"HEAD\")) private void second(CallbackInfo ci) { } }");
        assertEquals("[lambda$run$1()V]", value(annotation(method(node("mod/mixin/A"), "first"), "Inject"), "method").toString());
        assertEquals("[lambda$run$2()V]", value(annotation(method(node("mod/mixin/A"), "second"), "Inject"), "method").toString());
    }

    @Test
    void whatHappensInsideAConstructorIsWrappedWhereMixinTakesNothingElse() throws Exception {
        oldGame = new String[] {"package g; public class Commands { public final String all; public Commands(String side) { set(side, 1); all = side; } public int set(String s, int n) { return n; } public void done() { } }"};
        newGame = new String[] {oldGame[0], "package org.spongepowered.asm.mixin; public class MixinEnvironment { public enum Feature { } }"};
        translate(null, IMPORTS + "@Mixin(g.Commands.class) public class A { public static String log = \"\";"
                + " @Inject(method = \"<init>\", at = @At(value = \"INVOKE\", target = \"Lg/Commands;set(Ljava/lang/String;I)I\")) private void add(String side, CallbackInfo ci) { log += side + ci.id; }"
                + " @Inject(method = \"<init>\", at = @At(value = \"INVOKE\", target = \"Lg/Commands;set(Ljava/lang/String;I)I\", shift = At.Shift.AFTER)) private void later(CallbackInfo ci) { log += \" later\"; }"
                + " @Inject(method = \"<init>\", at = @At(\"RETURN\")) private void fine(CallbackInfo ci) { }"
                + " @Inject(method = \"<init>\", cancellable = true, at = @At(value = \"INVOKE\", target = \"Lg/Commands;set(Ljava/lang/String;I)I\")) private void stop(CallbackInfo ci) { ci.cancel(); } }");
        assertNotNull(annotation(method(node("mod/mixin/A"), "fine"), "Inject"));
        assertFalse(has(node("mod/mixin/A"), "stop"), "a constructor cannot be left halfway");
        Map<String, byte[]> all = new TreeMap<>(Sources.compile(ANNOTATIONS));
        all.putAll(Sources.compile(newGame));
        all.putAll(classes);
        ClassLoader loader = Sources.loader(all);
        Class<?> mixin = loader.loadClass("mod.mixin.A");
        Object self = mixin.getDeclaredConstructor().newInstance();
        Object commands = loader.loadClass("g.Commands").getConstructors()[0].newInstance("server");
        List<Object> made = new ArrayList<>();
        Class<?> operation = loader.loadClass("com.llamalad7.mixinextras.injector.wrapoperation.Operation");
        Object original = Proxy.newProxyInstance(loader, new Class<?>[] {operation}, (proxy, method, arguments) -> {
            made.add(((Object[]) arguments[0])[2]);
            return 7;
        });
        int wrappers = 0;
        for (MethodNode node : node("mod/mixin/A").methods) {
            AnnotationNode wrap = annotation(node, "WrapOperation");
            if (wrap == null) continue;
            wrappers++;
            for (Method method : mixin.getDeclaredMethods()) {
                if (!method.getName().equals(node.name)) continue;
                method.setAccessible(true);
                assertEquals(7, method.getParameterCount() == 5 ? method.invoke(self, commands, "server", 3, original, "server") : method.invoke(self, commands, "server", 3, original), method.toString());
            }
        }
        assertEquals(2, wrappers);
        assertEquals("[3, 3]", made.toString());
        String log = (String) mixin.getField("log").get(null);
        assertTrue(log.contains("server<init>") && log.contains(" later"), log);
    }

    @Test
    void capturedVariablesAreAskedForOneByOne() {
        oldGame = new String[] {"package g; public class World { public void dig(String who, int x) { String block = \"b\"; int light = 3; String tool = \"t\"; tick(); } public void tick() {} public void id(int n) { tick(); } }"};
        newGame = new String[] {"package g; public class World { public void dig(Object by, String who, int x) { long xp = 4; String block = \"b\"; int light = 3; String tool = \"t\"; tick(); } public void tick() {} public void id(int n) { tick(); } }"};
        String at = "at = @At(value = \"INVOKE\", target = \"Lg/World;tick()V\"), locals = LocalCapture.CAPTURE_FAILHARD) private void ";
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A {"
                + " @Inject(method = \"dig\", " + at + "a(String who, int x, CallbackInfo ci, String block, int light, String tool) { mod.mixin.A.used(block + light + tool); } static void used(String s) { }"
                + " @Inject(method = \"id\", " + at + "b(int n, CallbackInfo ci) { } }");
        MethodNode a = method(node("mod/mixin/A"), "a");
        assertEquals("(Ljava/lang/Object;Ljava/lang/String;ILorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;Ljava/lang/String;ILjava/lang/String;)V", a.desc);
        StringBuilder ordinals = new StringBuilder();
        for (int i = 4; i < 7; i++) {
            AnnotationNode local = a.invisibleParameterAnnotations[i].get(0);
            assertEquals("Lcom/llamalad7/mixinextras/sugar/Local;", local.desc);
            ordinals.append(value(local, "ordinal")).append(' ');
        }
        assertEquals("1 1 2 ", ordinals.toString()); // who and x come before them
        assertNull(value(annotation(a, "Inject"), "locals"));
    }

    @Test
    void aVariableThatIsNotThereIsNotAskedFor() {
        oldGame = new String[] {"package g; public class World { public void dig(int x) { String block = \"b\" + x; tick(); hashCode(block); } public void tick() {} public void hashCode(String s) {} }"};
        newGame = new String[] {"package g; public class World { public void dig(int x) { tick(); } public void tick() {} public void hashCode(String s) {} }"};
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A {"
                + " @Inject(method = \"dig\", at = @At(value = \"INVOKE\", target = \"Lg/World;tick()V\")) private void a(int x, CallbackInfo ci, @Local String block) { }"
                + " @Inject(method = \"dig\", at = @At(value = \"INVOKE\", target = \"Lg/World;tick()V\")) private void b(CallbackInfo ci, @Local int x) { } }");
        assertFalse(has(node("mod/mixin/A"), "a"), "Mixin would stop the game");
        assertTrue(has(node("mod/mixin/A"), "b"));
    }

    @Test
    void aResultIsAVariableOnceItIsStored() {
        oldGame = new String[] {"package g; public class World { public void dig() { String block = (String) (Object) find(); tick(); } public Object find() { return null; } public void tick() {} }"};
        newGame = new String[] {"package g; public class World { public void dig() { String block = (String) (Object) find(); tick(); } public Object find() { return null; } public void tick() {} public int extra() { return 1; } }"};
        String at = "@Inject(method = \"dig\", at = @At(value = \"INVOKE_ASSIGN\", target = \"Lg/World;find()Ljava/lang/Object;\")) private void ";
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A { " + at + "a(CallbackInfo ci, @Local String block) { } " + at.replace("INVOKE_ASSIGN", "INVOKE") + "b(CallbackInfo ci, @Local String block) { } }");
        assertTrue(has(node("mod/mixin/A"), "a"));
        assertFalse(has(node("mod/mixin/A"), "b"), "it is not there before the call");
    }

    @Test
    void whatAHandlerDoesNotUseIsNotAskedFor() {
        oldGame = new String[] {"package g; public class World { public void dig(java.util.List<String> all) { boolean gone = true; for (String one : all) { long n = 1; tick(); } } public void tick() {} }"};
        newGame = new String[] {"package g; public class World { public void dig(java.util.List<String> all) { for (String one : all) { tick(); } } public void tick() {} }"};
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A { static String last;"
                + " @Inject(method = \"dig\", at = @At(value = \"INVOKE\", target = \"Lg/World;tick()V\"), locals = LocalCapture.CAPTURE_FAILHARD)"
                + " private void a(java.util.List all, CallbackInfo ci, boolean gone, java.util.Iterator each, String one, long n) { last = one; }"
                + " @Inject(method = \"dig\", at = @At(value = \"INVOKE\", target = \"Lg/World;tick()V\"), locals = LocalCapture.CAPTURE_FAILHARD)"
                + " private void b(java.util.List all, CallbackInfo ci, boolean gone, java.util.Iterator each) { each.next(); } }");
        assertEquals("(Ljava/util/List;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;Ljava/lang/String;)V", method(node("mod/mixin/A"), "a").desc);
        assertEquals("(Ljava/util/List;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;Ljava/util/Iterator;)V", method(node("mod/mixin/A"), "b").desc);
    }

    @Test
    void aVariableHasToBeThereInEveryPlace() {
        oldGame = new String[] {"package g; public class World { public int find(int x) { String s = \"\" + x; if (x > 2) return 1; return s.length(); } }"};
        newGame = new String[] {"package g; public class World { public int find(int x) { if (x > 2) return 1; String s = \"\" + x; return s.length(); } }"};
        String at = "@Inject(method = \"find\", at = @At(value = \"RETURN\"ORDINAL)) private void ";
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A { " + at.replace("ORDINAL", "") + "a(CallbackInfoReturnable<Integer> ci, @Local String s) { } "
                + at.replace("ORDINAL", ", ordinal = 1") + "b(CallbackInfoReturnable<Integer> ci, @Local String s) { } }");
        assertFalse(has(node("mod/mixin/A"), "a"));
        assertTrue(has(node("mod/mixin/A"), "b"));
    }

    @Test
    void aVariableIsThereUpToTheEndOfItsBlock() {
        oldGame = new String[] {"package g; public class World { public void set(String s) { String old = other(); if (old != null) { String last = old; last.length(); } } public String other() { return null; } }"};
        newGame = new String[] {"package g; public class World { public void set(String s) { String old = other(); if (old != null) { String last = old; last.length(); } } public String other() { return null; } public void more() { } }"};
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A {"
                + " @Inject(method = \"set\", at = @At(value = \"INVOKE\", target = \"Ljava/lang/String;length()I\", shift = At.Shift.AFTER)) private void a(CallbackInfo ci, @Local(ordinal = 2) String last) { } }");
        assertTrue(has(node("mod/mixin/A"), "a"));
    }

    @Test
    void aMethodThatOnlyCallsItsLargerSelfIsFollowedThere() {
        oldGame = new String[] {"package g; public class Player { public int open(String menu) { close(); send(menu); return 1; } public void close() {} public void send(String s) {} }"};
        newGame = new String[] {"package g; public class Player { public int open(String menu) { return open(menu, (Runnable) null); } public int open(String menu, Runnable extra) { close(); send(menu); return 1; }"
                + " public int open(long id) { return 0; } public void close() {} public void send(String s) {} }"};
        translate(null, IMPORTS + "@Mixin(g.Player.class) public class A {"
                + " @Redirect(method = \"open\", at = @At(value = \"INVOKE\", target = \"Lg/Player;close()V\")) private void stay(g.Player p) { }"
                + " @Inject(method = \"open(Ljava/lang/String;)I\", at = @At(value = \"INVOKE\", target = \"Lg/Player;send(Ljava/lang/String;)V\")) private void sent(String menu, CallbackInfoReturnable<Integer> ci) { }"
                + " @Inject(method = \"open(Ljava/lang/String;)I\", at = @At(\"HEAD\")) private void first(String menu, CallbackInfoReturnable<Integer> ci) { } }");
        for (String[] each : new String[][] {{"stay", "Redirect"}, {"sent", "Inject"}, {"first", "Inject"}}) {
            assertEquals("[open(Ljava/lang/String;Ljava/lang/Runnable;)I]", value(annotation(method(node("mod/mixin/A"), each[0]), each[1]), "method").toString(), each[0]);
        }
    }

    @Test
    void lambdasAreFoundEvenWhenTheirOldNameSaysNothing() {
        // Fabric's names for them are numbers, and what Forge compiled anew has Java's own.
        oldGame = new String[] {"package g; public class Game { public void a() {} public void b() {} public void run() { Runnable x = () -> a(); Runnable y = () -> b(); } }"};
        newGame = new String[] {"package g; public class Game { public void a() {} public void b() {} public void extra() {} public void start() { Runnable n = () -> extra(); Runnable x = () -> a(); Runnable y = () -> b(); } }"};
        translate(null, IMPORTS + "@Mixin(g.Game.class) public class A {"
                + " @Inject(method = \"lambda$run$0\", at = @At(\"HEAD\")) private void first(CallbackInfo ci) { } }");
        assertEquals("[lambda$start$1()V]", value(annotation(method(node("mod/mixin/A"), "first"), "Inject"), "method").toString());
    }

    @Test
    void theOnlyLambdaOfItsShapeIsTheRightOne() {
        oldGame = new String[] {"package net.minecraft; public class Screen { public void press() {} }",
                "package net.minecraft; public class Keys { public void a() {} public void run(Screen s) { Runnable x = () -> s.press(); Runnable y = () -> a(); }"
                        + " public static void two(Screen s, int[] n) { Runnable x = () -> { s.press(); n[0]++; }; } }"};
        newGame = new String[] {"package net.minecraft; public class Screen { public void press() {} public static void hook(Screen s) {} }",
                "package net.minecraft; public class Keys { public void a() {} public void type(Screen s) { Runnable n = () -> a(); Runnable x = () -> Screen.hook(s); Runnable y = () -> a(); }"
                        + " public static void two(Screen s, int[] n) { Runnable x = () -> { n[0]++; Screen.hook(s); }; } }"};
        translate(null, IMPORTS + "@Mixin(net.minecraft.Keys.class) public class A {"
                + " @Inject(method = \"lambda$run$0(Lnet/minecraft/Screen;)V\", at = @At(value = \"INVOKE\", target = \"Lnet/minecraft/Screen;press()V\")) private static void before(CallbackInfo ci) { }"
                + " @Inject(method = \"lambda$two$2\", at = @At(\"HEAD\")) private static void order(Screen s, int[] n, CallbackInfo ci) { } }".replace("Screen s, int", "net.minecraft.Screen s, int"));
        assertEquals("([ILnet/minecraft/Screen;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", method(node("mod/mixin/A"), "order").desc);
        assertEquals("[lambda$type$1(Lnet/minecraft/Screen;)V]", value(annotation(method(node("mod/mixin/A"), "before"), "Inject"), "method").toString());
        assertEquals("Lnet/minecraft/Screen;hook(Lnet/minecraft/Screen;)V", value(at("before", "Inject"), "target"));
    }
}
