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

class MixinRewriterTest {
    private static final String[] ANNOTATIONS = {
            "package org.spongepowered.asm.mixin; public @interface Mixin { Class<?>[] value() default {}; String[] targets() default {}; }",
            "package org.spongepowered.asm.mixin; public @interface Shadow { String prefix() default \"shadow$\"; }",
            "package org.spongepowered.asm.mixin; public @interface Final { }",
            "package org.spongepowered.asm.mixin; public @interface Overwrite { }",
            "package org.spongepowered.asm.mixin.gen; public @interface Accessor { String value() default \"\"; }",
            "package org.spongepowered.asm.mixin.gen; public @interface Invoker { String value() default \"\"; }",
            "package org.spongepowered.asm.mixin.injection; public @interface At { String value(); String target() default \"\"; }",
            "package org.spongepowered.asm.mixin.injection; public @interface Inject { String[] method(); At[] at(); int require() default -1; boolean cancellable() default false; }",
            "package org.spongepowered.asm.mixin.injection; public @interface Redirect { String[] method(); At at(); int require() default -1; }",
            "package org.spongepowered.asm.mixin.injection.callback; public class CallbackInfo { public void cancel() {} }",
    };
    private static final String IMPORTS = "package mod.mixin; import org.spongepowered.asm.mixin.*; import org.spongepowered.asm.mixin.gen.*;"
            + " import org.spongepowered.asm.mixin.injection.*; import org.spongepowered.asm.mixin.injection.callback.*; ";

    private String[] oldGame;
    private String[] newGame;
    private Notes notes;
    private Map<String, Object> config;
    private Map<String, byte[]> classes;
    private Set<String> open;
    private final Set<String> fixed = new java.util.TreeSet<>();

    @BeforeEach
    void game() {
        oldGame = new String[] {
                "package g; public class World { protected int time; private String name; public void tick(int n) { save(); } public void save() {} public void rain() {} private int light(int x) { return x; } }",
                "package g; public class Gone { public void tick() {} }"};
        newGame = new String[] {
                "package g.level; public class World { protected int time; private String name; public void tick(Object by, int n) { save(true); } public void save(boolean all) {} private int light(int x) { return x; } }"};
    }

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

    private void translate(String refmap, String... mixins) {
        Map<String, byte[]> library = Sources.compile(ANNOTATIONS);
        Map<String, byte[]> before = Sources.compile(oldGame);
        Map<String, byte[]> after = new TreeMap<>(Sources.compile(newGame));
        after.putAll(library);
        Map<String, byte[]> all = new TreeMap<>(before);
        all.putAll(library);
        Map<String, byte[]> mod = Sources.compile(all, mixins);
        GameIndex from = new GameIndex(source(all));
        GameIndex host = new GameIndex(source(after));
        host.fix(fixed);
        all.putAll(library);
        NameMap names = new AcrossNames(before.keySet(), from, after.keySet(), host);
        notes = new Notes();
        Map<String, byte[]> resources = new TreeMap<>();
        List<String> list = mod.keySet().stream().filter(n -> n.startsWith("mod/mixin/")).map(n -> n.substring(10)).collect(Collectors.toList());
        StringBuilder json = new StringBuilder("{\"required\":true,\"package\":\"mod.mixin\",\"refmap\":\"r.json\",\"injectors\":{\"defaultRequire\":1},\"mixins\":[");
        for (String name : list) json.append(json.charAt(json.length() - 1) == '[' ? "" : ",").append('"').append(name).append('"');
        resources.put("mod.mixins.json", json.append("]}").toString().getBytes(StandardCharsets.UTF_8));
        if (refmap != null) resources.put("r.json", refmap.getBytes(StandardCharsets.UTF_8));
        MixinRewriter rewriter = new MixinRewriter("mod", names, from, host, notes);
        MixinRewriter.Result prepared = rewriter.rewrite(java.util.Collections.singletonList("mod.mixins.json"), mod, resources);
        Rewritten rewritten = new ClassRewriter("mod", names, from, host, notes).rename(prepared.renamed).rewrite(prepared.classes);
        classes = rewritten.classes;
        open = rewritten.open;
        config = Json.parseObject(new String(prepared.resources.get("mod.mixins.json"), StandardCharsets.UTF_8));
    }

    private ClassNode node(String name) {
        ClassNode node = new ClassNode();
        assertNotNull(classes.get(name), name + " is not in " + classes.keySet());
        new ClassReader(classes.get(name)).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError(name + " is gone"));
    }

    private static boolean has(ClassNode node, String name) {
        return node.methods.stream().anyMatch(m -> m.name.equals(name));
    }

    private static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; annotation.values != null && i < annotation.values.size(); i += 2) {
            if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static AnnotationNode annotation(MethodNode method, String simpleName) {
        List<AnnotationNode> all = new ArrayList<>();
        if (method.visibleAnnotations != null) all.addAll(method.visibleAnnotations);
        if (method.invisibleAnnotations != null) all.addAll(method.invisibleAnnotations);
        return all.stream().filter(a -> a.desc.endsWith("/" + simpleName + ";")).findFirst().orElse(null);
    }

    private static String calls(MethodNode method) {
        StringBuilder text = new StringBuilder();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode) text.append(((MethodInsnNode) insn).owner).append('.').append(((MethodInsnNode) insn).name).append(((MethodInsnNode) insn).desc).append(' ');
            if (insn instanceof FieldInsnNode) text.append(((FieldInsnNode) insn).owner).append('.').append(((FieldInsnNode) insn).name).append(' ');
        }
        return text.toString();
    }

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
    void aRedirectWhoseCallChangedShapeIsSwitchedOff() {
        translate(null, IMPORTS + "@Mixin(g.World.class) public class A { @Redirect(method = \"tick\", at = @At(value = \"INVOKE\", target = \"Lg/World;save()V\")) private void noSave(g.World w) {} }");
        assertFalse(has(node("mod/mixin/A"), "noSave"));
        assertEquals(1, notes.count(Notes.Kind.MIXIN));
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
        String duck = use.replaceAll(".*?(\\S+)\\.getTheName.*", "$1");
        assertFalse(duck.startsWith("mod/mixin/"), duck);
        ClassNode plain = node(duck);
        assertEquals("g/level/World.name ", calls(method(plain, "getTheName")));
        assertEquals("g/level/World.time ", calls(method(plain, "setTime")));
        assertEquals("g/level/World.light(I)I ", calls(method(plain, "callLight")));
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
        assertFalse(has(node("mod/mixin/WorldMixin"), "early"));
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
}
