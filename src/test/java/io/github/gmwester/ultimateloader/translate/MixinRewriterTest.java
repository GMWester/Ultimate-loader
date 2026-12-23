package io.github.gmwester.ultimateloader.translate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.ClassSource;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.link.AcrossNames;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.util.Json;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

class MixinRewriterTest extends MixinBench {
    @Test
    void targetsAreRenamedAndTheRefmapIsNoLongerNeeded() {
        translate("{\"mappings\":{\"mod/mixin/A\":{\"lightish\":\"Lg/World;light(I)I\"}}}",
                IMPORTS + "@Mixin(g.World.class) public class A { @Inject(method = \"lightish\", at = @At(\"HEAD\"), require = 1) private void onLight(int x, CallbackInfo ci) {} }");
        MethodNode handler = method(node("mod/mixin/A"), "onLight");
        assertEquals("[light(I)I]", value(annotation(handler, "Inject"), "method").toString());
        assertEquals(0, value(annotation(handler, "Inject"), "require"));
        assertNull(config.get("refmap"));
        assertEquals(Boolean.FALSE, config.get("required"));
        assertEquals(0L, ((Map<?, ?>) config.get("injectors")).get("defaultRequire"));
        assertEquals("[A]", config.get("mixins").toString());
        assertTrue(notes.isEmpty(), notes.toString());
    }

    @Test
    void aChangeToAMethodThatIsGoneIsSwitchedOffAlone() {
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A { @Inject(method = \"rain\", at = @At(\"HEAD\")) private void onRain(CallbackInfo ci) {}"
                + " @Inject(method = \"light\", at = @At(\"HEAD\")) private void onLight(int x, CallbackInfo ci) {} }");
        assertFalse(has(node("mod/mixin/A"), "onRain"));
        assertTrue(has(node("mod/mixin/A"), "onLight"));
        assertEquals(1, notes.count(Notes.Kind.MIXIN));
    }

    @Test
    void aMixinForAClassThatIsGoneLeavesTheList() {
        translate(null, IMPORTS + "@Mixin(g.Gone.class) public class A { @Inject(method = \"tick\", at = @At(\"HEAD\")) private void t(CallbackInfo ci) {} }",
                IMPORTS + "@Mixin(targets = \"g.World\") public class B { }");
        assertEquals("[B]", config.get("mixins").toString());
        assertFalse(classes.containsKey("mod/mixin/A"));
        assertEquals(1, notes.count(Notes.Kind.MIXIN));
    }

    @Test
    void aHandlerIsFittedWhenItsTargetTakesMoreArguments() {
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A { @Inject(method = \"tick\", at = @At(value = \"INVOKE\", target = \"Lg/World;save()V\"))"
                + " private void onTick(int n, CallbackInfo ci) { ci.cancel(); } }");
        ClassNode a = node("mod/mixin/A");
        MethodNode handler = method(a, "onTick");
        assertEquals("(Ljava/lang/Object;ILorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", handler.desc);
        AnnotationNode inject = annotation(handler, "Inject");
        assertEquals("[tick(Ljava/lang/Object;I)V]", value(inject, "method").toString());
        assertEquals("Lg/level/World;save(Z)V", value((AnnotationNode) ((List<?>) value(inject, "at")).get(0), "target"));
        String inner = a.methods.stream().filter(m -> m.name.matches("ultimateloader\\$\\w+\\$onTick")).findFirst().get().desc;
        assertEquals("(ILorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", inner);
    }

    @Test
    void shadowsBecomeOrdinaryAccess() {
        translate(null, IMPORTS + "@Mixin(g.World.class) public abstract class A { @Shadow private String name; @Shadow @Final protected int time; @Shadow private int light(int x) { return 0; }"
                + " @Shadow public abstract void rain(); public String mine() { name = \"x\" + time; rain(); return name + light(3); } }");
        ClassNode a = node("mod/mixin/A");
        assertTrue(a.fields.isEmpty(), "shadow fields are gone");
        assertFalse(has(a, "light") || has(a, "rain"));
        String mine = calls(method(a, "mine"));
        assertTrue(mine.contains("g/level/World.name") && mine.contains("g/level/World.time"), mine);
        assertTrue(open.contains("g/level/World.name") && open.contains("g/level/World.light(I)I"), open.toString());
        assertEquals(1, notes.count(Notes.Kind.CALL)); // rain
    }

    @Test
    void accessorsBecomeAPlainInterfaceTheGameClassHas() {
        translate(null, IMPORTS + "@Mixin(g.World.class) public interface Acc { @Accessor(\"name\") String getTheName(); @Accessor void setTime(int t); @Invoker(\"light\") int callLight(int x); }",
                "package mod; public class Use { public static String of(g.World w) { return ((mod.mixin.Acc) w).getTheName() + ((mod.mixin.Acc) w).callLight(2); } }");
        String use = calls(method(node("mod/Use"), "of"));
        String duck = use.replaceAll(".*?(\\S+)\\.(\\S+)getTheName.*", "$1");
        String prefix = use.replaceAll(".*?(\\S+)\\.(\\S+)getTheName.*", "$2");
        assertTrue(prefix.startsWith("ultimateloader$"), prefix); // two mods may both call it getTheName
        assertFalse(duck.startsWith("mod/mixin/"), duck);
        ClassNode plain = node(duck);
        assertEquals("g/level/World.name ", calls(method(plain, prefix + "getTheName")));
        assertEquals("g/level/World.time ", calls(method(plain, prefix + "setTime")));
        assertEquals("g/level/World.light(I)I ", calls(method(plain, prefix + "callLight")));
        assertEquals("[" + duck + "]", node("mod/mixin/Acc").interfaces.toString());
        assertEquals("[Acc]", config.get("mixins").toString());
        assertTrue(ClassInfo.read(classes.get(duck)).isInterface());
    }

    @Test
    void overwritesNeedTheSameMethod() {
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A { @Overwrite private int light(int x) { return 7; } @Overwrite public void rain() {} }");
        assertTrue(has(node("mod/mixin/A"), "light"));
        assertFalse(has(node("mod/mixin/A"), "rain"));
        assertEquals(1, notes.count(Notes.Kind.MIXIN));
    }

    @Test
    void classesNoMixinCanChange() {
        String[] mixins = {IMPORTS + "@Mixin(lib.Type.class) public class TypeMixin implements mod.Extra { public int extra() { return 1; } }",
                "package mod; public interface Extra { int extra(); }",
                IMPORTS + "@Mixin(g.World.class) public class WorldMixin { @Inject(method = \"tick(I)V\", at = @At(\"HEAD\")) private void uses(CallbackInfo ci) { ((mod.Extra) (Object) new lib.Type()).extra(); }"
                        + " @Inject(method = \"tick(I)V\", at = @At(\"HEAD\")) private void plain(CallbackInfo ci) { } }"};
        String type = "package lib; public class Type { }";
        oldGame = new String[] {oldGame[0], type};
        newGame = new String[] {newGame[0], type};
        translate(null, mixins);
        assertTrue(has(node("mod/mixin/WorldMixin"), "uses"));
        assertEquals("[TypeMixin, WorldMixin]", config.get("mixins").toString());

        // Forge loads libraries before any mixin exists.
        fixed.add("lib/Type");
        translate(null, mixins);
        assertEquals("[WorldMixin]", config.get("mixins").toString());
        assertFalse(classes.containsKey("mod/mixin/TypeMixin"));
        assertFalse(has(node("mod/mixin/WorldMixin"), "uses"), "it relies on what the other one would have added");
        assertTrue(has(node("mod/mixin/WorldMixin"), "plain"));
    }

    @Test
    void olderMixinsAllowLess() {
        oldGame = new String[] {"package g; public class World { public World() { save(); } public void save() {} }", "package g; public interface Thing { static void make() {} }"};
        String[] mixins = {IMPORTS + "@Mixin(g.World.class) public class WorldMixin { @Inject(method = \"<init>()V\", at = @At(value = \"INVOKE\", target = \"Lg/World;save()V\")) private void early(CallbackInfo ci) { }"
                + " @Inject(method = \"<init>()V\", at = @At(\"RETURN\")) private void late(CallbackInfo ci) { } }",
                IMPORTS + "@Mixin(g.Thing.class) public interface ThingMixin { @Inject(method = \"make()V\", at = @At(\"HEAD\")) static void made(CallbackInfo ci) { } }"};
        newGame = oldGame.clone();
        translate(null, mixins);
        assertTrue(has(node("mod/mixin/WorldMixin"), "early"));
        assertTrue(has(node("mod/mixin/ThingMixin"), "made"));

        // The original Mixin before 0.8.6, as in Forge up to 1.20.4.
        newGame = new String[] {oldGame[0], oldGame[1], "package org.spongepowered.asm.mixin; public class MixinEnvironment { }"};
        translate(null, mixins);
        assertNull(annotation(method(node("mod/mixin/WorldMixin"), "early"), "Inject"));
        assertNotNull(annotation(method(node("mod/mixin/WorldMixin"), "early"), "WrapOperation"));
        assertTrue(has(node("mod/mixin/WorldMixin"), "late"));
        assertFalse(has(node("mod/mixin/ThingMixin"), "made"));

        // Fabric's own version of it is less strict than its number says.
        newGame = new String[] {newGame[0], newGame[1], newGame[2], "package org.spongepowered.asm.mixin; public class FabricUtil { }"};
        translate(null, mixins);
        assertTrue(has(node("mod/mixin/WorldMixin"), "early"));
        assertTrue(has(node("mod/mixin/ThingMixin"), "made"));
    }

    @Test
    void startValuesSurviveAConstructorThatMakesMoreOfItsKind() {
        // Mixin takes the inner "new Pack" for the end of the call to the parent, and the value would only be set there.
        oldGame = new String[] {"package g; public class Pack { public Pack(int n) { } }"};
        newGame = new String[] {"package g; public class Pack { public Pack(int n) { this(n, 0); } public Pack(int n, int m) { if (m > 1) new Pack(1); } }"};
        String mixin = IMPORTS + "@Mixin(g.Pack.class) public class PackMixin { private int a = 5; private Object b = new int[] {a, 2}; private int c; }";
        translate(null, mixin);
        ClassNode node = node("mod/mixin/PackMixin");
        MethodNode start = node.methods.stream().filter(m -> annotation(m, "Inject") != null).findFirst().orElseThrow(AssertionError::new);
        assertEquals("[<init>(II)V]", value(annotation(start, "Inject"), "method").toString(), "the other constructor ends up in this one");
        int set = 0;
        for (MethodNode m : node.methods) {
            if (m.name.equals("<init>")) continue;
            for (AbstractInsnNode insn : m.instructions) set += insn.getOpcode() == org.objectweb.asm.Opcodes.PUTFIELD ? 1 : 0;
        }
        assertEquals(2, set);
        for (AbstractInsnNode insn : method(node, "<init>").instructions) assertFalse(insn instanceof FieldInsnNode);

        newGame = oldGame;
        translate(null, mixin);
        assertTrue(node("mod/mixin/PackMixin").methods.stream().noneMatch(m -> annotation(m, "Inject") != null), "Mixin does it well otherwise");
    }

    @Test
    void whatRestsOnAFieldThatBecameSomethingElseGoes() {
        oldGame = new String[] {"package g; public class State { private java.util.ArrayList<String> values; private int n; public void fill() {} public void other() {} }", "package g; public class User { public void go() {} }"};
        newGame = new String[] {"package g; public class State { private java.util.HashMap<String, String> values; private int n; public void fill() {} public void other() {} }", oldGame[1]};
        translate(null, "package mod; public interface Holder { java.util.ArrayList<String> all(); }",
                IMPORTS + "@Mixin(g.State.class) public class StateMixin implements mod.Holder { @Shadow private java.util.ArrayList<String> values; @Shadow private int n;"
                        + " public java.util.ArrayList<String> all() { return values; } private void deeper() { all(); }"
                        + " @Inject(method = \"fill()V\", at = @At(\"HEAD\")) private void bad(CallbackInfo ci) { deeper(); }"
                        + " @Inject(method = \"other()V\", at = @At(\"HEAD\")) private void good(CallbackInfo ci) { n++; } }",
                "package mod; public class Help { public static void all(Object o) { ((mod.Holder) o).all().size(); } public static void direct(mod.Holder h) { h.all().size(); } }",
                IMPORTS + "@Mixin(g.User.class) public class UserMixin { @Inject(method = \"go()V\", at = @At(\"HEAD\")) private void uses(CallbackInfo ci) { ((mod.Holder) (Object) this).all().size(); }"
                        + " @Inject(method = \"go()V\", at = @At(\"HEAD\")) private void indirectly(CallbackInfo ci) { mod.Help.all(this); } @Inject(method = \"go()V\", at = @At(\"HEAD\")) private void fine(CallbackInfo ci) { this.toString(); } }");
        assertFalse(has(node("mod/mixin/StateMixin"), "bad"));
        assertTrue(has(node("mod/mixin/StateMixin"), "good"));
        assertFalse(has(node("mod/mixin/UserMixin"), "uses"));
        assertFalse(has(node("mod/mixin/UserMixin"), "indirectly"), "the mod's own helpers count too");
        assertTrue(has(node("mod/mixin/UserMixin"), "fine"));
    }

    @Test
    void aPlaceIsFollowedIntoTheMethodItMovedTo() {
        oldGame = new String[] {"package g; public class Mode { public int kind() { return 0; } }", "package g; public class Pen { public void bar() {} public void cross() {} }",
                "package g; public class Hud { Mode mode; Pen pen; public void draw(Pen p, float part) { p.cross(); if (mode.kind() == 1) pen.bar(); } }"};
        newGame = new String[] {oldGame[0], oldGame[1], "package g; public class Tick { public float part; }",
                "package g; public class Hud { Mode mode; Pen pen; public void draw(Pen p, Tick t) { }"
                        + " private void drawCross(Pen p, Tick t) { if (mode.kind() == 2) p.cross(); } private void drawBar(Pen p, Tick t) { if (mode.kind() == 1) pen.bar(); } }"};
        rules = "convert Tick -> float: Tick.part\n";
        translate(null, IMPORTS + "@Mixin(g.Hud.class) public class A { @Inject(method = \"draw\", at = @At(value = \"INVOKE\", target = \"Lg/Mode;kind()I\")) private void mine(g.Pen p, float part, CallbackInfo ci) { p.bar(); } }");
        MethodNode front = method(node("mod/mixin/A"), "mine");
        assertEquals("[drawBar(Lg/Pen;Lg/Tick;)V]", value(annotation(front, "Inject"), "method").toString());
        assertEquals("(Lg/Pen;Lg/Tick;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", front.desc);
        assertTrue(calls(node("mod/mixin/A")).contains("g/Tick.part"));
        assertEquals(0, notes.count(Notes.Kind.MIXIN));
    }

    @Test
    void whatIsNoLongerHandedOverIsMadeWhereARuleSaysHow() {
        oldGame = new String[] {"package g; public class Stack { }", "package g; public class World { public void draw(Stack s) { } }"};
        newGame = new String[] {oldGame[0], "package g; public class World { public void draw() { } }"};
        String mixin = IMPORTS + "@Mixin(g.World.class) public class A { @Inject(method = \"draw\", at = @At(\"HEAD\")) private void mine(g.Stack s, CallbackInfo ci) { } }";
        translate(null, mixin);
        assertFalse(has(node("mod/mixin/A"), "mine"));
        rules = "default Stack -> new Stack()\n";
        translate(null, mixin);
        assertTrue(calls(node("mod/mixin/A")).contains("g/Stack.<init>()V"));
    }

    @Test
    void someMixinsHaveNoPlaceOnForge() {
        unwanted = java.util.Collections.singleton("mod/mixin/A");
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A { @Inject(method = \"rain\", at = @At(\"HEAD\")) private void a(CallbackInfo ci) {} }",
                IMPORTS + "@Mixin(g.World.class) public class B { @Inject(method = \"light\", at = @At(\"HEAD\")) private void b(int x, CallbackInfo ci) {} }");
        assertEquals("[B]", config.get("mixins").toString());
        assertFalse(classes.containsKey("mod/mixin/A"));
        assertEquals(0, notes.count(Notes.Kind.MIXIN)); // nothing is missing, the host does it itself
        assertTrue(MixinRewriter.notOnForge().contains("net/fabricmc/fabric/mixin/resource/loader/DefaultResourcePackMixin"));
    }

    @Test
    void amongSeveralMethodsOfOneNameTheOneThatGrewIsFound() {
        oldGame = new String[] {"package g; public class World { public void load(String s, int n) { } public void load(long l) { } }"};
        newGame = new String[] {"package g; public class World { public void load(String s, int n, boolean b) { } public void load(String s, int n, boolean b, boolean c) { } public void load(long l) { } public void load() { } }"};
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A { @Inject(method = \"load(Ljava/lang/String;I)V\", at = @At(\"HEAD\")) private void mine(String s, int n, CallbackInfo ci) { } }");
        assertEquals("[load(Ljava/lang/String;IZ)V]", value(annotation(method(node("mod/mixin/A"), "mine"), "Inject"), "method").toString());
    }

    @Test
    void partsThatRelyOnEachOtherGoTogether() {
        String mixin = IMPORTS + "@Mixin(g.World.class) public class A { @Inject(method = \"rain\", at = @At(\"HEAD\")) private void a(CallbackInfo ci) {} @Inject(method = \"light\", at = @At(\"HEAD\")) private void b(int x, CallbackInfo ci) {} }";
        translate(null, mixin);
        assertEquals("[A]", config.get("mixins").toString());
        unwanted = java.util.Collections.singleton("whole mod/mixin/A");
        translate(null, mixin);
        assertEquals("[]", config.get("mixins").toString());
        assertFalse(classes.containsKey("mod/mixin/A"));
    }

    @Test
    void theGamesOwnMethodStaysWhenItHasChangedALot() {
        String rest = " public void a() { } public void b() { } public void c() { } public void d() { } public void e() { } public void f() { } public void g() { } }";
        oldGame = new String[] {"package g; public class World { public void load() { a(); b(); c(); d(); } public void save() { a(); b(); c(); d(); e(); f(); }" + rest};
        newGame = new String[] {"package g; public class World { public void load() { a(); e(); f(); d(); } public void save() { a(); net.neoforged.Hooks.fire(); net.neoforged.Hooks.fire(); net.neoforged.Hooks.fire(); b(); c(); d(); e(); g(); f(); }" + rest,
                "package net.neoforged; public class Hooks { public static void fire() { } }"};
        String mixin = IMPORTS + "@Mixin(g.World.class) public class A { @Overwrite public void load() { } @Overwrite public void save() { } }";
        translate(null, mixin);
        assertFalse(has(node("mod/mixin/A"), "load"), "what replaces it is made of the old one");
        assertTrue(has(node("mod/mixin/A"), "save"), "that one does nearly the same as before");
        assertTrue(notes.toString().contains("has changed"), notes.toString());
        otherGame = false; // it was a loader then, and the mod was made for this version
        translate(null, mixin);
        assertTrue(has(node("mod/mixin/A"), "load"));
    }

    @Test
    void whatReliesOnAPartThatDoesNotFitGoesWithIt() {
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A { private String seen; private int count; private boolean on; private String start = \"x\"; private String kept;"
                + " @Inject(method = \"rain\", at = @At(\"HEAD\")) private void fill(CallbackInfo ci) { Runnable r = () -> { seen = \"a\"; count = 4; }; r.run(); on = true; start = \"b\"; kept = \"c\"; }"
                + " @Inject(method = \"light\", at = @At(\"HEAD\")) private void reads(int x, CallbackInfo ci) { use(); }"
                + " private void use() { System.out.println(seen.length()); }"
                + " @Inject(method = \"light\", at = @At(\"HEAD\")) private void counts(int x, CallbackInfo ci) { System.out.println(count); }"
                + " @Inject(method = \"light\", at = @At(\"HEAD\")) private void keeps(int x, CallbackInfo ci) { kept = \"d\"; }"
                + " @Inject(method = \"light\", at = @At(\"RETURN\")) private void asks(int x, CallbackInfo ci) { if (seen != null) System.out.println(on + start + kept.length()); seen = null; } }");
        ClassNode a = node("mod/mixin/A");
        assertFalse(has(a, "fill"));
        assertFalse(has(a, "reads"), "it would read nothing");
        assertFalse(has(a, "counts"));
        assertTrue(has(a, "keeps") && has(a, "asks"), "these can do without");
        assertEquals(3, notes.count(Notes.Kind.MIXIN));
        assertTrue(notes.toString().contains("seen"), notes.toString());
    }

    @Test
    void theJavaLevelIsOneTheHostKnows() {
        String mixin = IMPORTS + "@Mixin(g.World.class) public class A { @Inject(method = \"light\", at = @At(\"HEAD\")) private void b(int x, CallbackInfo ci) {} }";
        level = "JAVA_25";
        translate(null, mixin);
        assertEquals("JAVA_25", config.get("compatibilityLevel")); // nothing is known about this host
        String[] more = java.util.Arrays.copyOf(newGame, newGame.length + 1);
        more[newGame.length] = "package org.spongepowered.asm.mixin; public class MixinEnvironment { public enum CompatibilityLevel { JAVA_6, JAVA_17, JAVA_22, MAX_SUPPORTED } }";
        newGame = more;
        translate(null, mixin);
        assertEquals("JAVA_22", config.get("compatibilityLevel"));
        level = "JAVA_17";
        translate(null, mixin);
        assertEquals("JAVA_17", config.get("compatibilityLevel"));
    }

    @Test
    void placesAreWrittenTheWayTheHostsMixinWantsThem() {
        theirs = ANNOTATIONS.clone();
        for (int i = 0; i < theirs.length; i++) theirs[i] = theirs[i].replace("Redirect { String[] method(); At at();", "Redirect { String[] method(); At[] at();");
        oldGame = new String[] {"package g; public class World { public void tick() { one(); two(); three(); } public void one() {} public void two() {} public void three() {} }"};
        newGame = oldGame;
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A {"
                + " @Redirect(method = \"tick\", at = @At(value = \"INVOKE\", target = \"Lg/World;one()V\")) private void a(g.World w) { }"
                + " @Redirect(method = \"tick\", at = {@At(value = \"INVOKE\", target = \"Lg/World;two()V\"), @At(value = \"INVOKE\", target = \"Lg/World;three()V\")}) private void b(g.World w) { w.one(); } }");
        List<String> targets = new java.util.ArrayList<>();
        for (MethodNode method : node("mod/mixin/A").methods) {
            if (method.name.equals("<init>")) continue;
            Object at = value(annotation(method, "Redirect"), "at");
            assertTrue(at instanceof AnnotationNode, method.name + " has " + at);
            targets.add(value((AnnotationNode) at, "target") + " " + calls(method));
        }
        java.util.Collections.sort(targets);
        assertEquals("[Lg/World;one()V , Lg/World;three()V g/World.one()V , Lg/World;two()V g/World.one()V ]", targets.toString());
    }

    @Test
    void aMixinHasWhatItsParentKnowsOfTheGame() {
        oldGame = new String[] {"package g; public class World { protected int time; public int light() { return 1; } public void tick() { } }", "package g; public class Big extends World { public void grow() { } }"};
        newGame = new String[] {"package g.level; public class World { protected int time; public int light() { return 1; } public void tick() { } }", "package g.level; public class Big extends World { public void grow() { } }"};
        translate(null, IMPORTS + "@Mixin(g.World.class) public abstract class A { @Shadow protected int time; @Shadow public abstract int light(); @Inject(method = \"tick\", at = @At(\"HEAD\")) private void a(CallbackInfo ci) { light(); } }",
                IMPORTS + "@Mixin(g.Big.class) public abstract class B extends A { @Inject(method = \"grow\", at = @At(\"HEAD\")) private void b(CallbackInfo ci) { time = light(); } }");
        ClassNode b = node("mod/mixin/B");
        StringBuilder all = new StringBuilder();
        for (MethodNode method : b.methods) all.append(calls(method));
        assertTrue(all.toString().contains("g/level/Big.light()I"), all.toString());
        assertTrue(all.toString().contains("g/level/Big.time"), all.toString());
        assertEquals(0, notes.count(Notes.Kind.CALL));
        assertEquals(0, notes.count(Notes.Kind.FIELD));
    }
}
