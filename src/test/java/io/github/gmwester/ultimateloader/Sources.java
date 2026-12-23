package io.github.gmwester.ultimateloader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/** Compiles Java source inside a test, so tests can use made-up games and mods. */
public final class Sources {
    private Sources() {}

    /** Each text is one source file. Returns internal class name to class file. */
    public static Map<String, byte[]> compile(String... files) {
        return compile(new TreeMap<String, byte[]>(), files);
    }

    /** Compiles against classes from an earlier call. */
    public static Map<String, byte[]> compile(Map<String, byte[]> against, String... files) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> problems = new DiagnosticCollector<>();
        StandardJavaFileManager standard = compiler.getStandardFileManager(problems, null, null);
        Memory memory = new Memory(standard, against);
        List<JavaFileObject> units = new ArrayList<>();
        for (String text : files) {
            String name = text.replaceAll("(?s).*?\\b(?:class|interface|enum)\\s+(\\w+).*", "$1");
            String pack = text.matches("(?s)\\s*package .*") ? text.replaceAll("(?s)\\s*package\\s+([\\w.]+);.*", "$1").replace('.', '/') + "/" : "";
            units.add(new SimpleJavaFileObject(URI.create("string:///" + pack + name + ".java"), JavaFileObject.Kind.SOURCE) {
                @Override
                public CharSequence getCharContent(boolean ignore) {
                    return text;
                }
            });
        }
        boolean ok = compiler.getTask(null, memory, problems, Arrays.asList("-source", "8", "-target", "8", "-Xlint:-options", "-g"), null, units).call();
        if (!ok) {
            StringBuilder message = new StringBuilder();
            for (Diagnostic<?> d : problems.getDiagnostics()) message.append(d).append('\n');
            throw new IllegalStateException(message.toString());
        }
        return memory.output;
    }

    private static final class Memory extends ForwardingJavaFileManager<StandardJavaFileManager> {
        private final Map<String, byte[]> against;
        private final Map<String, byte[]> output = new TreeMap<>();

        Memory(StandardJavaFileManager next, Map<String, byte[]> against) {
            super(next);
            this.against = against;
        }

        @Override
        public Iterable<JavaFileObject> list(JavaFileManager.Location location, String pack, java.util.Set<JavaFileObject.Kind> kinds, boolean recurse)
                throws IOException {
            List<JavaFileObject> all = new ArrayList<>();
            if (location == javax.tools.StandardLocation.CLASS_PATH) {
                for (Map.Entry<String, byte[]> c : against.entrySet()) {
                    String in = c.getKey().contains("/") ? c.getKey().substring(0, c.getKey().lastIndexOf('/')).replace('/', '.') : "";
                    if (in.equals(pack)) all.add(new Compiled(c.getKey(), c.getValue()));
                }
                return all;
            }
            for (JavaFileObject f : super.list(location, pack, kinds, recurse)) all.add(f);
            return all;
        }

        @Override
        public String inferBinaryName(JavaFileManager.Location location, JavaFileObject file) {
            return file instanceof Compiled ? ((Compiled) file).name.replace('/', '.') : super.inferBinaryName(location, file);
        }

        @Override
        public JavaFileObject getJavaFileForOutput(JavaFileManager.Location location, String name, JavaFileObject.Kind kind, FileObject sibling) {
            String internal = name.replace('.', '/');
            return new SimpleJavaFileObject(URI.create("mem:///" + internal + ".class"), JavaFileObject.Kind.CLASS) {
                @Override
                public OutputStream openOutputStream() {
                    return new ByteArrayOutputStream() {
                        @Override
                        public void close() {
                            output.put(internal, toByteArray());
                        }
                    };
                }
            };
        }
    }

    private static final class Compiled extends SimpleJavaFileObject {
        private final String name;
        private final byte[] content;

        Compiled(String name, byte[] content) {
            super(URI.create("mem:///" + name + ".class"), JavaFileObject.Kind.CLASS);
            this.name = name;
            this.content = content;
        }

        @Override
        public java.io.InputStream openInputStream() {
            return new java.io.ByteArrayInputStream(content);
        }
    }

    /** Loads classes from an earlier call. */
    public static ClassLoader loader(Map<String, byte[]> classes) {
        return new ClassLoader(Sources.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] content = classes.get(name.replace('.', '/'));
                if (content == null) throw new ClassNotFoundException(name);
                return defineClass(name, content, 0, content.length);
            }
        };
    }

    /** The entries for {@link Jars}, one per class. */
    public static Object[] entries(Map<String, byte[]> classes, Object... more) {
        List<Object> entries = new ArrayList<>(Arrays.asList(more));
        for (Map.Entry<String, byte[]> c : classes.entrySet()) {
            entries.add(c.getKey() + ".class");
            entries.add(c.getValue());
        }
        return entries.toArray();
    }
}
