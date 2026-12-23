package io.github.gmwester.ultimateloader.translate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.JarSet;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EvidenceTest {
    @TempDir Path dir;

    @Test
    void findsWhatAModUsesThatTheGameDoesNotHave() throws Exception {
        Map<String, byte[]> old = Sources.compile("package net.minecraft; public class class_1 { public int field_1; public void method_1() {} public void method_2(int x) {} }",
                "package net.minecraft; public class class_2 extends class_1 { }", "package net.minecraft; public class class_3 { public static void method_3() {} }");
        Path mod = Jars.write(dir.resolve("mod.jar"), Sources.entries(Sources.compile(old, "package m; import net.minecraft.*; public class M extends class_2 {"
                + " void a(class_2 c) { c.method_1(); method_2(c.field_1); class_3.method_3(); System.out.println(other.Lib.class); } }",
                "package other; public class Lib { }")));
        GameIndex same = new GameIndex(new JarSet(Jars.write(dir.resolve("old.jar"), Sources.entries(old))));
        assertEquals("[]", Evidence.missing(mod, same).toString());
        GameIndex newer = new GameIndex(new JarSet(Jars.write(dir.resolve("new.jar"), Sources.entries(Sources.compile(
                "package net.minecraft; public class class_1 { public int field_1; public void method_1() {} public void method_2(long x) {} }",
                "package net.minecraft; public class class_2 extends class_1 { }")))));
        // A whole class that is not there may just belong to the other side, client or server.
        assertEquals("[net/minecraft/class_2.method_2(I)V]", Evidence.missing(mod, newer).toString());
    }

    @Test
    void mixinsAreLookedAtToo() throws Exception {
        Map<String, byte[]> game = Sources.compile("package net.minecraft; public class class_1 { public void method_1(int now) {} public void method_2() {} }",
                "package org.spongepowered.asm.mixin; public @interface Mixin { Class<?>[] value(); }",
                "package org.spongepowered.asm.mixin.injection; public @interface At { String value(); }",
                "package org.spongepowered.asm.mixin.injection; public @interface Inject { String[] method(); At[] at(); }");
        String mixin = "package m; import org.spongepowered.asm.mixin.*; import org.spongepowered.asm.mixin.injection.*; @Mixin(net.minecraft.class_1.class) public class X { @Inject(method = \"tick\", at = @At(\"HEAD\")) void h() {} }";
        GameIndex host = new GameIndex(new JarSet(Jars.write(dir.resolve("game.jar"), Sources.entries(game))));
        for (String[] target : new String[][] {{"method_1()V", "false"}, {"method_2()V", "true"}}) {
            Path mod = Jars.write(dir.resolve("mod.jar"), Sources.entries(Sources.compile(game, mixin), "x.json",
                    "{\"package\":\"m\",\"refmap\":\"r.json\",\"mixins\":[\"X\"]}", "r.json", "{\"mappings\":{\"m/X\":{\"tick\":\"Lnet/minecraft/class_1;" + target[0] + "\"}}}"));
            assertEquals(Boolean.valueOf(target[1]), Evidence.mixinsFit(mod, java.util.Collections.singletonList("x.json"), host), target[0]);
        }
    }

    @Test
    void collectsTheIdsAModWasMadeWith() throws Exception {
        Path mod = Jars.write(dir.resolve("mod.jar"), Sources.entries(Sources.compile(
                Sources.compile("package net.minecraft; public class class_1 { public int field_7; public void method_1() {} }"),
                "package m; public class M { int a(net.minecraft.class_1 c) { c.method_1(); return c.field_7; } }")));
        assertEquals(new HashSet<>(Arrays.asList("class_1", "method_1", "field_7")), Evidence.ids(mod));
    }

    @Test
    void forgeHasIdsOfItsOwn() throws Exception {
        Path mod = Jars.write(dir.resolve("mod.jar"), Sources.entries(Sources.compile(
                Sources.compile("package net.minecraft; public class Item { public int f_7_; public int field_8_b; public void m_1_() {} public void func_2_a_() {} }"),
                "package m; public class M extends net.minecraft.Item { static String forReflection = \"m_99_\"; public void m_1_() {} int m_ok() { return 1; } int a(net.minecraft.Item c) { c.func_2_a_(); return c.f_7_ + c.field_8_b; } }")));
        assertEquals(new HashSet<>(Arrays.asList("m_1_", "f_7_", "func_2_a_", "field_8_b")), Evidence.srgIds(mod));
    }

    @Test
    void whatTheGameHasClosedIsAsGoodAsGone() throws Exception {
        String[] open = {"package net.minecraft; public class Id { public Id(String s) {} public int n; protected void p() {} }"};
        Path mod = Jars.write(dir.resolve("mod.jar"), Sources.entries(Sources.compile(Sources.compile(open),
                "package m; public class M extends net.minecraft.Id { M() { super(null); p(); } static int a() { return new net.minecraft.Id(\"x\").n; } }")));
        GameIndex closed = new GameIndex(new JarSet(Jars.write(dir.resolve("new.jar"), Sources.entries(Sources.compile(
                "package net.minecraft; public class Id { private Id(String s) {} private int n; protected void p() {} }")))));
        assertEquals("[net/minecraft/Id.<init>(Ljava/lang/String;)V, net/minecraft/Id.n]", Evidence.missing(mod, closed).toString());
        // Unless the mod has it opened.
        assertEquals("[net/minecraft/Id.n]", Evidence.missing(mod, closed, name -> true, java.util.Collections.singleton("net/minecraft/Id.<init>(Ljava/lang/String;)V")).toString());
    }
}
