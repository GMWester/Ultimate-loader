package io.github.gmwester.ultimateloader.game;

import io.github.gmwester.ultimateloader.util.Files2;
import io.github.gmwester.ultimateloader.util.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * What mods add to the game's classes. A mixin with an interface gives that interface to every class it changes,
 * and other code then calls the interface's methods right on those classes.
 */
public final class Added {
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";

    private final Map<String, Set<String>> interfaces = new TreeMap<>();

    /** @param inside whether to look at the mods inside each of them as well */
    public static Added by(Collection<Path> jars, boolean inside) {
        Added added = new Added();
        for (Path jar : jars) added.read(jar, inside);
        return added;
    }

    /** What cannot be read adds nothing. */
    private void read(Path jar, boolean inside) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                String name = entry.getName();
                if (inside && name.endsWith(".jar")) inside(content(zip, entry));
                if (name.endsWith(".json") && name.indexOf('/') < 0) config(zip, content(zip, entry));
            }
        } catch (IOException | RuntimeException e) {
            // Whoever loads this file will say what is wrong with it.
        }
    }

    private void inside(byte[] jar) throws IOException {
        Path file = Files.createTempFile("inside-", ".jar");
        try {
            Files.write(file, jar);
            read(file, true);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static byte[] content(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return Files2.readAll(in);
        }
    }

    private void config(ZipFile zip, byte[] json) throws IOException {
        Map<String, Object> config;
        try {
            config = Json.parseObject(new String(json, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException | ClassCastException e) {
            return; // some other file
        }
        if (!(config.get("package") instanceof String)) return;
        for (String side : new String[] {"mixins", "client", "server"}) {
            if (!(config.get(side) instanceof List)) continue;
            for (Object mixin : (List<?>) config.get(side)) {
                ZipEntry entry = zip.getEntry((config.get("package") + "." + mixin).replace('.', '/') + ".class");
                if (entry != null) mixin(content(zip, entry));
            }
        }
    }

    private void mixin(byte[] content) {
        List<String> has = new ArrayList<>();
        List<String> targets = new ArrayList<>();
        new ClassReader(content).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                if (interfaces != null) Collections.addAll(has, interfaces);
            }

            @Override
            public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                return !desc.equals(MIXIN) ? null : new AnnotationVisitor(Opcodes.ASM9) {
                    @Override
                    public AnnotationVisitor visitArray(String key) {
                        return new AnnotationVisitor(Opcodes.ASM9) {
                            @Override
                            public void visit(String ignored, Object target) {
                                targets.add(target instanceof Type ? ((Type) target).getInternalName() : target.toString().replace('.', '/'));
                            }
                        };
                    }
                };
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        for (String target : targets) {
            for (String one : has) give(target, one);
        }
    }

    public void give(String target, String added) {
        interfaces.computeIfAbsent(target, k -> new TreeSet<>()).add(added);
    }

    public void include(Added other) {
        for (Map.Entry<String, Set<String>> entry : other.interfaces.entrySet()) {
            for (String one : entry.getValue()) give(entry.getKey(), one);
        }
    }

    /** By the class that gets them. */
    public Map<String, Set<String>> interfaces() {
        return interfaces;
    }

    /** The same under other names. A class without a new name is left out. */
    public Added under(UnaryOperator<String> names) {
        Added now = new Added();
        for (Map.Entry<String, Set<String>> entry : interfaces.entrySet()) {
            String target = names.apply(entry.getKey());
            for (String one : entry.getValue()) {
                String there = names.apply(one);
                if (target != null && there != null) now.give(target, there);
            }
        }
        return now;
    }
}
