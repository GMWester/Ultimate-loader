package io.github.gmwester.ultimateloader.mod;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.Jars;
import io.github.gmwester.ultimateloader.Sources;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

class ModReaderTest {
    @TempDir Path dir;

    private ModInfo only(Object... entries) {
        ModFile file = ModReader.read(Jars.write(dir.resolve("mod.jar"), entries));
        assertNull(file.problem());
        assertEquals(1, file.identities().size(), file.identities().toString());
        return file.identities().get(0);
    }

    @Test
    void fabric() {
        ModInfo mod = only("fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"demo\",\"version\":\"1.2\",\"name\":\"Demo\","
                + "\"entrypoints\":{\"main\":[\"a.Main\",{\"adapter\":\"kotlin\",\"value\":\"a.Kt\"}],\"client\":\"a.Client\"},"
                + "\"mixins\":[\"demo.mixins.json\",{\"config\":\"demo.client.json\",\"environment\":\"client\"}],"
                + "\"accessWidener\":\"demo.accesswidener\",\"environment\":\"*\",\"jars\":[{\"file\":\"META-INF/jars/lib.jar\"}],"
                + "\"depends\":{\"minecraft\":\"~1.20\",\"fabricloader\":\">=0.14\",\"fabric-api\":\"*\"},"
                + "\"suggests\":{\"other\":\"*\"},\"provides\":[\"olddemo\"]}");
        assertEquals(Loader.FABRIC, mod.loader);
        assertEquals("demo 1.2 (Demo)", mod.id + " " + mod.version + " (" + mod.name + ")");
        assertTrue(mod.game.contains(McVersion.parse("1.20.4")));
        assertFalse(mod.game.contains(McVersion.parse("1.21")));
        assertEquals("[a.Main, kotlin:a.Kt]", mod.entrypoints.get("main").toString());
        assertEquals("[a.Client]", mod.entrypoints.get("client").toString());
        assertEquals("[demo.mixins.json, demo.client.json (client)]", mod.mixins.toString());
        assertEquals("demo.accesswidener", mod.accessRules);
        assertEquals("[META-INF/jars/lib.jar]", mod.nestedJars.toString());
        assertEquals("[fabricloader, fabric-api]", mod.requiredIds().toString());
        assertEquals("[olddemo]", mod.provides.toString());
    }

    @Test
    void quilt() {
        ModInfo mod = only("quilt.mod.json", "{\"schema_version\":1,\"quilt_loader\":{\"group\":\"g\",\"id\":\"demo\",\"version\":\"2.0\","
                + "\"metadata\":{\"name\":\"Demo Q\"},\"intermediate_mappings\":\"net.fabricmc:intermediary\","
                + "\"entrypoints\":{\"init\":\"a.Main\",\"client_init\":[\"a.Client\"]},"
                + "\"depends\":[\"other\",{\"id\":\"minecraft\",\"versions\":\">=1.19 <1.20\"},{\"id\":\"quilt_loader\",\"versions\":\"*\"}],"
                + "\"jars\":[\"META-INF/jars/x.jar\"]},\"mixin\":\"demo.mixins.json\",\"access_widener\":[\"demo.aw\"]}");
        assertEquals(Loader.QUILT, mod.loader);
        assertEquals("demo", mod.id);
        assertEquals("Demo Q", mod.name);
        assertTrue(mod.game.contains(McVersion.parse("1.19.2")));
        assertFalse(mod.game.contains(McVersion.parse("1.20.1")));
        assertEquals("[a.Main]", mod.entrypoints.get("init").toString());
        assertEquals("[demo.mixins.json]", mod.mixins.toString());
        assertEquals("demo.aw", mod.accessRules);
        assertEquals("[other, quilt_loader]", mod.requiredIds().toString());
    }

    private static String toml(String loaderId, String range) {
        return "modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\n[[mods]]\nmodId=\"demo\"\nversion=\"${file.jarVersion}\"\n"
                + "displayName=\"Demo\"\n[[dependencies.demo]]\nmodId=\"" + loaderId + "\"\nmandatory=true\nversionRange=\"[1,)\"\n"
                + "[[dependencies.demo]]\nmodId=\"minecraft\"\nmandatory=true\nversionRange=\"" + range + "\"\n";
    }

    @Test
    void forge() {
        ModInfo mod = only("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nImplementation-Version: 3.4\nMixinConfigs: a.json,b.json\n\n",
                "META-INF/mods.toml", toml("forge", "[1.20.1,1.21)"),
                "META-INF/accesstransformer.cfg", "public net.minecraft.world.item.Item f_1_\n");
        assertEquals(Loader.FORGE, mod.loader);
        assertEquals("demo 3.4", mod.id + " " + mod.version);
        assertTrue(mod.game.contains(McVersion.parse("1.20.1")));
        assertFalse(mod.game.contains(McVersion.parse("1.21")));
        assertEquals("[a.json, b.json]", mod.mixins.toString());
        assertEquals("META-INF/accesstransformer.cfg", mod.accessRules);
    }

    @Test
    void neoforgeInItsOwnFile() {
        ModInfo mod = only("META-INF/neoforge.mods.toml", toml("neoforge", "[1.21.1]") + "[[mixins]]\nconfig=\"m.json\"\n");
        assertEquals(Loader.NEOFORGE, mod.loader);
        assertEquals("[1.21.1]", mod.game.releases().toString());
        assertEquals("[m.json]", mod.mixins.toString());
    }

    @Test
    void neoforgeBeforeItHadItsOwnFile() {
        assertEquals(Loader.NEOFORGE, only("META-INF/mods.toml", toml("neoforge", "[1.20.4]")).loader);
    }

    @Test
    void aDescriptionForForgeAloneIsNoForgeMod() {
        // Some authors leave one in their Fabric file, without any code for Forge behind it.
        String toml = "modLoader=\"javafml\"\nloaderVersion=\"\"\n[[mods]]\nmodId=\"a\"\n";
        Path only = Jars.write(dir.resolve("only.jar"), "fabric.mod.json", "{\"id\":\"a\"}", "META-INF/mods.toml", toml, "a/A.class", Sources.compile("package a; class A { }").get("a/A"));
        assertEquals("[Fabric mod a ]", ModReader.read(only).identities().toString());
        byte[] marked = Sources.compile("package net.minecraftforge.fml.common; public @interface Mod { String value(); }", "package a; @net.minecraftforge.fml.common.Mod(\"a\") class A { }").get("a/A");
        Path both = Jars.write(dir.resolve("both.jar"), "fabric.mod.json", "{\"id\":\"a\"}", "META-INF/mods.toml", toml, "a/A.class", marked);
        assertEquals("[Fabric mod a , Forge mod a ]", ModReader.read(both).identities().toString());
    }

    @Test
    void dependenciesUnderAWrongNameStillCount() {
        Path jar = Jars.write(dir.resolve("a.jar"), "META-INF/mods.toml", "modLoader=\"javafml\"\n[[mods]]\nmodId=\"one\"\n[[mods]]\nmodId=\"two\"\n"
                + "[[dependencies.two]]\nmodId=\"known\"\nmandatory=true\nversionRange=\"\"\n[[dependencies.oldname]]\nmodId=\"lib\"\nmandatory=true\nversionRange=\"[1,)\"\n");
        assertEquals("[lib]", ModReader.read(jar).identities().get(0).requiredIds().toString());
    }

    @Test
    void severalModsInOneForgeFile() {
        ModFile file = ModReader.read(Jars.write(dir.resolve("two.jar"), "META-INF/mods.toml",
                "modLoader=\"javafml\"\n[[mods]]\nmodId=\"one\"\n[[mods]]\nmodId=\"two\"\n"));
        assertEquals(1, file.identities().size());
        assertEquals("one", file.identities().get(0).id);
        assertEquals("[two]", file.identities().get(0).provides.toString());
    }

    private static byte[] modClass(String annotation, String range) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "a/Main", null, "java/lang/Object", null);
        AnnotationVisitor av = cw.visitAnnotation(annotation, true);
        av.visit("modid", "olddemo");
        av.visit("version", "0.9");
        if (range != null) av.visit("acceptedMinecraftVersions", range);
        av.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void oldForgeFromInfoFile() {
        ModInfo mod = only("mcmod.info", "[{\"modid\":\"demo\",\"name\":\"Demo\",\"version\":\"1\",\"mcversion\":\"1.7.10\"}]");
        assertEquals(Loader.FORGE, mod.loader);
        assertEquals("[1.7.10]", mod.game.releases().toString());
    }

    @Test
    void oldForgeFromItsMainClass() {
        ModInfo mod = only("a/Main.class", modClass("Lnet/minecraftforge/fml/common/Mod;", "[1.12,1.13)"), "mcmod.info", "not json at all");
        assertEquals(Loader.FORGE, mod.loader);
        assertEquals("olddemo 0.9", mod.id + " " + mod.version);
        assertEquals("[1.12, 1.12.1, 1.12.2]", mod.game.releases().toString());
    }

    @Test
    void oldForgePackageNamesNarrowTheVersion() {
        ModInfo upTo17 = only("a/Main.class", modClass("Lcpw/mods/fml/common/Mod;", null));
        assertTrue(upTo17.game.contains(McVersion.parse("1.7.10")));
        assertFalse(upTo17.game.contains(McVersion.parse("1.8")));
        ModInfo from18 = only("a/Main.class", modClass("Lnet/minecraftforge/fml/common/Mod;", null));
        assertTrue(from18.game.contains(McVersion.parse("1.8.9")));
        assertFalse(from18.game.contains(McVersion.parse("1.7.10")));
        assertFalse(from18.game.contains(McVersion.parse("1.13")));
    }

    @Test
    void liteLoaderRiftAndModLoader() {
        ModInfo lite = only("litemod.json", "{\"name\":\"demo\",\"displayName\":\"Demo\",\"version\":\"1\",\"mcversion\":\"1.12.2\"}");
        assertEquals(Loader.LITELOADER, lite.loader);
        assertEquals("[1.12.2]", lite.game.releases().toString());
        assertEquals(Loader.RIFT, only("riftmod.json", "{\"id\":\"demo\",\"name\":\"Demo\"}").loader);
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_6, Opcodes.ACC_PUBLIC, "mod_Demo", null, "BaseMod", null);
        cw.visitEnd();
        ModInfo oldest = only("mod_Demo.class", cw.toByteArray());
        assertEquals(Loader.MODLOADER, oldest.loader);
        assertEquals("mod_Demo", oldest.id);
    }

    @Test
    void oneFileForSeveralLoaders() {
        ModFile file = ModReader.read(Jars.write(dir.resolve("multi.jar"),
                "fabric.mod.json", "{\"id\":\"demo\",\"version\":\"1\",\"depends\":{\"minecraft\":\"1.21.1\"}}",
                "META-INF/neoforge.mods.toml", toml("neoforge", "[1.21.1]"),
                "META-INF/mods.toml", toml("forge", "[1.20.1]")));
        assertEquals("[FABRIC, NEOFORGE, FORGE]", Arrays.toString(file.identities().stream().map(m -> m.loader).toArray()));
    }

    @Test
    void aPlainLibraryIsNotAProblem() {
        ModFile file = ModReader.read(Jars.write(dir.resolve("lib.jar"), "a/B.txt", "x"));
        assertNull(file.problem());
        assertTrue(file.identities().isEmpty());
    }

    @Test
    void brokenFilesAreReportedNotThrown() throws IOException {
        Path text = Files.write(dir.resolve("page.jar"), "<html>404</html>".getBytes(StandardCharsets.UTF_8));
        assertEquals("This is not a mod file. It looks like a web page saved under the wrong name.", ModReader.read(text).problem());
        byte[] whole = Jars.bytes("fabric.mod.json", "{\"id\":\"demo\"}", "big.bin", new byte[5000]);
        Path cut = Files.write(dir.resolve("cut.jar"), Arrays.copyOf(whole, whole.length / 2));
        assertTrue(ModReader.read(cut).problem().contains("damaged"), ModReader.read(cut).problem());
        Path empty = Files.write(dir.resolve("empty.jar"), new byte[0]);
        assertTrue(ModReader.read(empty).problem().contains("empty"), ModReader.read(empty).problem());
        ModFile bad = ModReader.read(Jars.write(dir.resolve("bad.jar"), "fabric.mod.json", "{\"id\": oops"));
        assertTrue(bad.problem().contains("fabric.mod.json"), bad.problem());
    }

    @Test
    void contentsGiveTheFileItsIdentity() {
        ModFile one = ModReader.read(Jars.write(dir.resolve("1.jar"), "a", "x"));
        ModFile same = ModReader.read(Jars.write(dir.resolve("2.jar"), "a", "x"));
        ModFile other = ModReader.read(Jars.write(dir.resolve("3.jar"), "a", "y"));
        assertEquals(one.sha256(), same.sha256());
        assertNotEquals(one.sha256(), other.sha256());
        assertEquals(64, one.sha256().length());
    }
}
