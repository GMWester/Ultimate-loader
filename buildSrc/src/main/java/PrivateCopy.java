import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Enumeration;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/**
 * Packs our classes and our libraries into one jar, moving the libraries to a private package.
 * Minecraft and its loaders bring their own copies of the same libraries, in other versions.
 */
@CacheableTask
public abstract class PrivateCopy extends DefaultTask {
    @Classpath
    public abstract ConfigurableFileCollection getJars();

    @Input
    public abstract Property<String> getFrom();

    @Input
    public abstract Property<String> getTo();

    @Input
    public abstract MapProperty<String, String> getManifest();

    @OutputFile
    public abstract RegularFileProperty getOutput();

    @TaskAction
    public void pack() throws IOException {
        String from = getFrom().get().replace('.', '/') + "/";
        String to = getTo().get().replace('.', '/') + "/";
        Remapper remapper = new Remapper(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public String map(String name) {
                return name.startsWith(from) ? to + name.substring(from.length()) : name;
            }
        };
        Map<String, byte[]> entries = new TreeMap<>();
        for (File jar : getJars().getFiles()) {
            try (ZipFile zip = new ZipFile(jar)) {
                Enumeration<? extends ZipEntry> all = zip.entries();
                while (all.hasMoreElements()) {
                    ZipEntry entry = all.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory() || name.equals("module-info.class") || name.startsWith("META-INF/")) {
                        continue;
                    }
                    byte[] content = read(zip, entry);
                    if (name.endsWith(".class")) {
                        ClassReader reader = new ClassReader(content);
                        ClassWriter writer = new ClassWriter(0);
                        reader.accept(new ClassRemapper(writer, remapper), 0);
                        content = writer.toByteArray();
                    }
                    entries.put(remapper.map(name), content);
                }
            }
        }
        Manifest manifest = new Manifest();
        Attributes main = manifest.getMainAttributes();
        main.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        getManifest().get().forEach(main::putValue);
        File out = getOutput().get().getAsFile();
        try (JarOutputStream jar = new JarOutputStream(new java.io.FileOutputStream(out))) {
            entries.put("META-INF/MANIFEST.MF", bytes(manifest));
            write(jar, "META-INF/MANIFEST.MF", entries.remove("META-INF/MANIFEST.MF"));
            entries.forEach((name, content) -> {
                try {
                    write(jar, name, content);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
    }

    private static void write(JarOutputStream jar, String name, byte[] content) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(315619200000L); // fixed, so the same input gives the same file
        jar.putNextEntry(entry);
        jar.write(content);
        jar.closeEntry();
    }

    private static byte[] bytes(Manifest manifest) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        manifest.write(out);
        return out.toByteArray();
    }

    private static byte[] read(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }
}
