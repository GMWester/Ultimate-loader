package io.github.gmwester.ultimateloader.names;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reads the tables Mojang publishes for 1.14.4 up to 1.21.11. */
public final class ProguardReader {
    private ProguardReader() {}

    public static void read(Reader source, NameTable table) throws IOException {
        BufferedReader in = new BufferedReader(source);
        List<String> lines = new ArrayList<>();
        Map<String, String> official = new HashMap<>();
        for (String line; (line = in.readLine()) != null; ) {
            if (line.isEmpty() || line.charAt(0) == '#') continue;
            lines.add(line);
            int arrow = line.indexOf(" -> ");
            if (line.charAt(0) != ' ' && arrow > 0) {
                String name = line.substring(0, arrow).replace('.', '/');
                String hidden = line.substring(arrow + 4, line.length() - 1).replace('.', '/');
                official.put(name, hidden);
                table.classFor(hidden, Namespace.MOJANG, name);
            }
        }
        NameTable.ClassNames owner = null;
        for (String line : lines) {
            int arrow = line.indexOf(" -> ");
            if (arrow < 0) continue;
            String hidden = line.substring(arrow + 4);
            if (line.charAt(0) != ' ') {
                owner = table.classFor(hidden.substring(0, hidden.length() - 1).replace('.', '/'));
                continue;
            }
            // "    12:14:type name(arguments)" or "    type name"
            String left = line.substring(line.lastIndexOf(':', arrow) + 1, arrow).trim();
            int space = left.indexOf(' ');
            String type = desc(left.substring(0, space), official);
            int open = left.indexOf('(');
            if (open < 0) {
                NameTable.fieldFor(owner, hidden, type).set(Namespace.MOJANG, left.substring(space + 1));
                continue;
            }
            StringBuilder desc = new StringBuilder("(");
            String arguments = left.substring(open + 1, left.indexOf(')'));
            if (!arguments.isEmpty()) {
                for (String argument : arguments.split(",")) desc.append(desc(argument, official));
            }
            NameTable.methodFor(owner, hidden, desc.append(')').append(type).toString())
                    .set(Namespace.MOJANG, left.substring(space + 1, open));
        }
    }

    private static String desc(String type, Map<String, String> official) {
        int dimensions = 0;
        while (type.endsWith("[]")) {
            type = type.substring(0, type.length() - 2);
            dimensions++;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < dimensions; i++) out.append('[');
        switch (type) {
            case "void": return out.append('V').toString();
            case "boolean": return out.append('Z').toString();
            case "byte": return out.append('B').toString();
            case "char": return out.append('C').toString();
            case "short": return out.append('S').toString();
            case "int": return out.append('I').toString();
            case "long": return out.append('J').toString();
            case "float": return out.append('F').toString();
            case "double": return out.append('D').toString();
            default:
                String name = type.replace('.', '/');
                String hidden = official.get(name);
                return out.append('L').append(hidden == null ? name : hidden).append(';').toString();
        }
    }
}
