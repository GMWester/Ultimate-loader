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

/** Translates small mixins between two small games. */
abstract class MixinBench {
    static final String[] ANNOTATIONS = {
            "package org.spongepowered.asm.mixin; public @interface Mixin { Class<?>[] value() default {}; String[] targets() default {}; }",
            "package org.spongepowered.asm.mixin; public @interface Shadow { String prefix() default \"shadow$\"; }",
            "package org.spongepowered.asm.mixin; public @interface Final { }",
            "package org.spongepowered.asm.mixin; public @interface Overwrite { }",
            "package org.spongepowered.asm.mixin.gen; public @interface Accessor { String value() default \"\"; }",
            "package org.spongepowered.asm.mixin.gen; public @interface Invoker { String value() default \"\"; }",
            "package org.spongepowered.asm.mixin.injection; public @interface At { String value(); String target() default \"\"; int ordinal() default -1; Shift shift() default Shift.NONE; enum Shift { NONE, BEFORE, AFTER, BY } }",
            "package org.spongepowered.asm.mixin.injection; public @interface Inject { String[] method(); At[] at(); int require() default -1; boolean cancellable() default false; org.spongepowered.asm.mixin.injection.callback.LocalCapture locals() default org.spongepowered.asm.mixin.injection.callback.LocalCapture.NO_CAPTURE; }",
            "package org.spongepowered.asm.mixin.injection.callback; public class CallbackInfoReturnable<R> extends CallbackInfo { public R getReturnValue() { return null; } }",
            "package org.spongepowered.asm.mixin.injection.callback; public enum LocalCapture { NO_CAPTURE, CAPTURE_FAILSOFT, CAPTURE_FAILHARD }",
            "package org.spongepowered.asm.mixin.injection; public @interface Redirect { String[] method(); At at(); int require() default -1; }",
            "package org.spongepowered.asm.mixin.injection; public @interface ModifyArg { String[] method(); At at(); int index() default -1; }",
            "package com.llamalad7.mixinextras.injector; public @interface ModifyExpressionValue { String[] method(); org.spongepowered.asm.mixin.injection.At[] at(); }",
            "package com.llamalad7.mixinextras.injector; public @interface ModifyReceiver { String[] method(); org.spongepowered.asm.mixin.injection.At[] at(); }",
            "package com.llamalad7.mixinextras.injector; public @interface WrapWithCondition { String[] method(); org.spongepowered.asm.mixin.injection.At[] at(); }",
            "package com.llamalad7.mixinextras.injector.wrapoperation; public interface Operation<R> { R call(Object... args); }",
            "package com.llamalad7.mixinextras.injector.wrapoperation; public @interface WrapOperation { String[] method(); org.spongepowered.asm.mixin.injection.At[] at(); }",
            "package com.llamalad7.mixinextras.sugar; public @interface Local { int ordinal() default -1; }",
            "package org.spongepowered.asm.mixin.injection.callback; public class CallbackInfo { public final String id; public CallbackInfo(String id, boolean cancellable) { this.id = id; } public CallbackInfo() { this(null, false); } public void cancel() {} }",
    };
    static final String IMPORTS = "package mod.mixin; import org.spongepowered.asm.mixin.*; import org.spongepowered.asm.mixin.gen.*;"
            + " import org.spongepowered.asm.mixin.injection.*; import org.spongepowered.asm.mixin.injection.callback.*;"
            + " import com.llamalad7.mixinextras.injector.*; import com.llamalad7.mixinextras.injector.wrapoperation.*; import com.llamalad7.mixinextras.sugar.*; ";

    String[] oldGame;
    String[] newGame;
    /** What the mod was made with, when that is another Mixin than the host's. */
    String[] theirs = ANNOTATIONS;
    Set<String> unwanted = java.util.Collections.emptySet();
    String level = "JAVA_8";
    boolean otherGame = true;
    /** Rules like those that come with the loader, for these games. */
    String rules = "";
    Notes notes;
    Map<String, Object> config;
    Map<String, byte[]> classes;
    Set<String> open;
    final Set<String> fixed = new java.util.TreeSet<>();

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

    void translate(String refmap, String... mixins) {
        Map<String, byte[]> library = Sources.compile(ANNOTATIONS);
        Map<String, byte[]> before = Sources.compile(oldGame);
        Map<String, byte[]> after = new TreeMap<>(Sources.compile(newGame));
        after.putAll(library);
        Map<String, byte[]> all = new TreeMap<>(before);
        all.putAll(Sources.compile(theirs));
        Map<String, byte[]> mod = Sources.compile(all, mixins);
        GameIndex from = new GameIndex(source(all));
        GameIndex host = new GameIndex(source(after));
        host.fix(fixed);
        NameMap names = new AcrossNames(before.keySet(), from, after.keySet(), host);
        notes = new Notes();
        Map<String, byte[]> resources = new TreeMap<>();
        List<String> list = mod.keySet().stream().filter(n -> n.startsWith("mod/mixin/")).map(n -> n.substring(10)).collect(Collectors.toList());
        StringBuilder json = new StringBuilder("{\"compatibilityLevel\":\"" + level + "\",\"required\":true,\"package\":\"mod.mixin\",\"refmap\":\"r.json\",\"injectors\":{\"defaultRequire\":1},\"mixins\":[");
        for (String name : list) json.append(json.charAt(json.length() - 1) == '[' ? "" : ",").append('"').append(name).append('"');
        resources.put("mod.mixins.json", json.append("]}").toString().getBytes(StandardCharsets.UTF_8));
        if (refmap != null) resources.put("r.json", refmap.getBytes(StandardCharsets.UTF_8));
        io.github.gmwester.ultimateloader.link.NameMap same = new io.github.gmwester.ultimateloader.link.Chain();
        Rules parsed = Rules.parse(rules, new Shims(new java.util.HashMap<>()), before.keySet(), from, same, after.keySet(), host, same);
        MixinRewriter rewriter = new MixinRewriter("mod", names, from, host, notes).rules(parsed).without(unwanted).otherGame(otherGame);
        MixinRewriter.Result prepared = rewriter.rewrite(java.util.Collections.singletonList("mod.mixins.json"), mod, resources);
        Rewritten rewritten = new ClassRewriter("mod", names, from, host, notes).rename(prepared.renamed).rules(parsed).shims(prepared.shims).rewrite(prepared.classes);
        classes = rewritten.classes;
        open = rewritten.open;
        config = Json.parseObject(new String(prepared.resources.get("mod.mixins.json"), StandardCharsets.UTF_8));
    }

    ClassNode node(String name) {
        ClassNode node = new ClassNode();
        assertNotNull(classes.get(name), name + " is not in " + classes.keySet());
        new ClassReader(classes.get(name)).accept(node, 0);
        return node;
    }

    static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError(name + " is gone"));
    }

    static boolean has(ClassNode node, String name) {
        return node.methods.stream().anyMatch(m -> m.name.equals(name));
    }

    static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; annotation.values != null && i < annotation.values.size(); i += 2) {
            if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
        }
        return null;
    }

    static AnnotationNode annotation(MethodNode method, String simpleName) {
        List<AnnotationNode> all = new ArrayList<>();
        if (method.visibleAnnotations != null) all.addAll(method.visibleAnnotations);
        if (method.invisibleAnnotations != null) all.addAll(method.invisibleAnnotations);
        return all.stream().filter(a -> a.desc.endsWith("/" + simpleName + ";")).findFirst().orElse(null);
    }

    static String calls(ClassNode node) {
        return node.methods.stream().map(m -> calls(m)).collect(Collectors.joining());
    }

    static String calls(MethodNode method) {
        StringBuilder text = new StringBuilder();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode) text.append(((MethodInsnNode) insn).owner).append('.').append(((MethodInsnNode) insn).name).append(((MethodInsnNode) insn).desc).append(' ');
            if (insn instanceof FieldInsnNode) text.append(((FieldInsnNode) insn).owner).append('.').append(((FieldInsnNode) insn).name).append(' ');
        }
        return text.toString();
    }
}
