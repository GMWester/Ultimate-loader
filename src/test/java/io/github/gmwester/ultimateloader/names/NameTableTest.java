package io.github.gmwester.ultimateloader.names;

import static io.github.gmwester.ultimateloader.names.Namespace.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.io.StringReader;
import org.junit.jupiter.api.Test;

class NameTableTest {
    static final String MOJANG_TEXT = String.join("\n",
            "# (c) comment",
            "net.minecraft.core.BlockPos -> b:",
            "    int x -> a",
            "    12:12:int getX() -> a",
            "net.minecraft.world.Level -> a:",
            "    net.minecraft.core.BlockPos[] spots -> c",
            "    1:2:void <init>() -> <init>",
            "    3:9:boolean setBlock(net.minecraft.core.BlockPos,int[],java.lang.String) -> a",
            "    3:9:void run() -> run",
            "net.minecraft.world.Level$Inner -> a$x:",
            "");

    static NameTable table() throws IOException {
        NameTable t = new NameTable(McVersion.parse("1.20.1"));
        ProguardReader.read(new StringReader(MOJANG_TEXT), t);
        TinyReader.read(new StringReader("tiny\t2\t0\tofficial\tintermediary\n"
                + "c\ta\tnet/minecraft/class_10\n\tf\t[Lb;\tc\tfield_3\n\tm\t(Lb;[ILjava/lang/String;)Z\ta\tmethod_4\n\t\tp\t1\t\tname\n"
                + "c\tb\tnet/minecraft/class_20\n\tf\tI\ta\tfield_1\n\tm\t()I\ta\tmethod_2\n"
                + "c\ta$x\tnet/minecraft/class_10$class_11\n"), t);
        SrgReader.read(new StringReader("tsrg2 obf srg id\na net/minecraft/src/C_1_ 1\n\tc f_3_ 3\n\ta (Lb;[ILjava/lang/String;)Z m_4_ 4\n"
                + "\t\tstatic\n\t\t0 o p_1_ 1\nb net/minecraft/src/C_2_ 2\n\ta f_1_ 1\n\ta ()I m_2_ 2\n"), t);
        return t;
    }

    @Test
    void forgesNumbersForClassesAreNotTheirNames() throws IOException {
        NameTable t = new NameTable(McVersion.parse("1.20.1"));
        ProguardReader.read(new StringReader("net.minecraft.server.Main -> net.minecraft.server.Main:\nnet.minecraft.server.Main$1 -> net.minecraft.server.Main$a:\n"), t);
        SrgReader.read(new StringReader("tsrg2 obf srg id\nnet/minecraft/server/Main net/minecraft/server/Main 1\nnet/minecraft/server/Main$a net/minecraft/server/Main$C_2_ 2\n"), t);
        assertEquals("net/minecraft/server/Main$1", t.mapClass(OFFICIAL, SRG, "net/minecraft/server/Main$a"));
    }

    @Test
    void joinsEverySourceOnTheNamesInsideTheGame() throws IOException {
        NameTable t = table();
        assertEquals("net/minecraft/class_10", t.mapClass(MOJANG, INTERMEDIARY, "net/minecraft/world/Level"));
        assertEquals("net/minecraft/world/Level$Inner", t.mapClass(INTERMEDIARY, MOJANG, "net/minecraft/class_10$class_11"));
        String desc = "(Lnet/minecraft/core/BlockPos;[ILjava/lang/String;)Z";
        MemberNames m = t.method(MOJANG, "net/minecraft/world/Level", "setBlock", desc);
        assertEquals("method_4 m_4_ a", m.name(INTERMEDIARY) + " " + m.name(SRG) + " " + m.name(OFFICIAL));
        assertEquals("(Lnet/minecraft/class_20;[ILjava/lang/String;)Z", t.mapDesc(OFFICIAL, INTERMEDIARY, m.desc()));
        assertEquals("spots", t.field(INTERMEDIARY, "net/minecraft/class_10", "field_3").name(MOJANG));
        assertEquals("f_3_", t.field(MOJANG, "net/minecraft/world/Level", "spots").name(SRG));
    }

    @Test
    void newerForgeTablesUseMojangsClassNames() throws IOException {
        assertEquals("net/minecraft/world/Level", table().mapClass(OFFICIAL, SRG, "a"));
        assertEquals("a", table().mapClass(SRG, OFFICIAL, "net/minecraft/world/Level"));
    }

    @Test
    void idsAreFoundWithoutKnowingTheClass() throws IOException {
        NameTable t = table();
        assertEquals("setBlock", t.methodWithId(INTERMEDIARY, "method_4").name(MOJANG));
        assertEquals("setBlock", t.methodWithId(SRG, "m_4_").name(MOJANG));
        assertEquals("x", t.fieldWithId(INTERMEDIARY, "field_1").name(MOJANG));
        assertNull(t.methodWithId(INTERMEDIARY, "method_999"));
    }

    @Test
    void namesTheGameNeverHidStayAsTheyAre() throws IOException {
        NameTable t = table();
        assertEquals("run", t.method(MOJANG, "net/minecraft/world/Level", "run", "()V").name(INTERMEDIARY));
        assertEquals("java/lang/String", t.mapClass(MOJANG, INTERMEDIARY, "java/lang/String"));
        assertNull(t.method(MOJANG, "net/minecraft/world/Level", "nothing", "()V"));
        assertNull(t.method(MOJANG, "some/Mod", "run", "()V"));
    }

    @Test
    void olderFormats() throws IOException {
        NameTable t = new NameTable(McVersion.parse("1.12.2"));
        SrgReader.read(new StringReader("a net/minecraft/util/Color\n\ta BLACK\n\ta (I)La; func_1_a\n\tw field_2_x\n"), t);
        assertEquals("func_1_a", t.method(OFFICIAL, "a", "a", "(I)La;").name(SRG));
        assertEquals("net/minecraft/util/Color", t.mapClass(OFFICIAL, SRG, "a"));

        NameTable older = new NameTable(McVersion.parse("1.7.10"));
        SrgReader.read(new StringReader("PK: . net/minecraft/src\nCL: a net/minecraft/util/Color\nCL: b net/minecraft/util/Box\n"
                + "FD: a/w net/minecraft/util/Color/field_2_x\n"
                + "MD: a/a (ILb;)La; net/minecraft/util/Color/func_1_a (ILnet/minecraft/util/Box;)Lnet/minecraft/util/Color;\n"), older);
        assertEquals("func_1_a", older.method(OFFICIAL, "a", "a", "(ILb;)La;").name(SRG));
        assertEquals("w", older.field(SRG, "net/minecraft/util/Color", "field_2_x").name(OFFICIAL));

        NameTable tiny = new NameTable(McVersion.parse("1.16.5"));
        TinyReader.read(new StringReader("v1\tofficial\tintermediary\nCLASS\ta\tnet/minecraft/class_10\n"
                + "FIELD\ta\tI\tb\tfield_1\nMETHOD\ta\t(La;)V\tc\tmethod_2\n"), tiny);
        assertEquals("c", tiny.method(INTERMEDIARY, "net/minecraft/class_10", "method_2", "(Lnet/minecraft/class_10;)V").name(OFFICIAL));
        assertEquals("b", tiny.field(INTERMEDIARY, "net/minecraft/class_10", "field_1").name(OFFICIAL));
    }

    @Test
    void nestedClassesWithoutTheirOwnLineFollowTheirOuterClass() throws IOException {
        assertEquals("net/minecraft/world/Level$Unlisted", table().mapClass(OFFICIAL, MOJANG, "a$Unlisted"));
        assertEquals("net/minecraft/class_10$1", table().mapClass(MOJANG, INTERMEDIARY, "net/minecraft/world/Level$1"));
    }
}
