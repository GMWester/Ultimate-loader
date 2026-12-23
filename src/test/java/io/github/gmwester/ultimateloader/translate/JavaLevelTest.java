package io.github.gmwester.ultimateloader.translate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.game.ClassSource;
import io.github.gmwester.ultimateloader.game.GameIndex;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

class JavaLevelTest implements Opcodes {
    /** Java as it was before 21, as far as this test uses it. */
    private static final class Before21 implements ClassSource {
        @Override
        public byte[] find(String name) {
            if (!name.equals("java/util/List")) return null;
            ClassWriter list = new ClassWriter(0);
            list.visit(V1_8, ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, name, null, "java/lang/Object", new String[] {"java/util/Collection"});
            list.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "get", "(I)Ljava/lang/Object;", null, null).visitEnd();
            list.visitEnd();
            return list.toByteArray();
        }

        @Override
        public Set<String> names() {
            return Collections.singleton("java/util/List");
        }
    }

    private static Map<String, byte[]> mod() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V21, ACC_PUBLIC, "m/M", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "last", "(Ljava/util/List;)Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "reversed", "()Ljava/util/List;", true);
        mv.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "getFirst", "()Ljava/lang/Object;", true);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "which", "(Ljava/lang/Object;)I", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ICONST_0);
        mv.visitInvokeDynamicInsn("typeSwitch", "(Ljava/lang/Object;I)I", new Handle(H_INVOKESTATIC, "java/lang/runtime/SwitchBootstraps", "typeSwitch",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;[Ljava/lang/Object;)Ljava/lang/invoke/CallSite;", false),
                Type.getObjectType("java/lang/String"), Type.getObjectType("java/lang/Integer"));
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitLabel(new Label());
        cw.visitEnd();
        Map<String, byte[]> classes = new HashMap<>();
        classes.put("m/M", cw.toByteArray());
        return classes;
    }

    @Test
    void methodsOfANewerJavaAreBroughtAlong() throws Exception {
        Map<String, byte[]> lowered = new JavaLevel(V17, new GameIndex(new Before21())).lower(mod(), "home/");
        assertEquals(61, lowered.get("m/M")[7]);
        assertTrue(lowered.containsKey("home/OlderJava"));
        Class<?> type = new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) {
                byte[] content = lowered.get(name.replace('.', '/'));
                return defineClass(name, content, 0, content.length);
            }
        }.loadClass("m.M");
        assertEquals("c", type.getMethod("last", java.util.List.class).invoke(null, java.util.Arrays.asList("a", "b", "c")));
        if (JavaLevel.running() >= V21) return; // that Java has the switch itself, so it is not replaced
        assertEquals(1, type.getMethod("which", Object.class).invoke(null, 5));
    }

    @Test
    void theSwitchOverTypes() throws Throwable {
        java.lang.invoke.MethodHandle choose = io.github.gmwester.ultimateloader.runtime.OlderJava.typeSwitch(null, "x",
                java.lang.invoke.MethodType.methodType(int.class, Object.class, int.class), String.class, 7, "ALPHA", Number.class).getTarget();
        assertEquals("0 1 3 4 -1 4", (int) choose.invoke((Object) "s", 0) + " " + (int) choose.invoke((Object) 7, 0) + " " + (int) choose.invoke((Object) 8, 0) + " "
                + (int) choose.invoke(new Object(), 0) + " " + (int) choose.invoke((Object) null, 0) + " " + (int) choose.invoke((Object) "s", 1));
    }

    @Test
    void nothingChangesWhenTheJavaIsNewEnough() throws Exception {
        Map<String, byte[]> mod = mod();
        assertSame(mod, new JavaLevel(V21, new GameIndex()).lower(mod, "home/"));
    }

    @Test
    void java8IsTooOldForMostOfIt() {
        java.io.IOException e = assertThrows(java.io.IOException.class, () -> new JavaLevel(V1_8, new GameIndex()).lower(mod(), "home/"));
        assertEquals("It was made for Java 21, and this game runs on Java 8. Choose Java 21 for this instance to use it.", e.getMessage());
    }
}
