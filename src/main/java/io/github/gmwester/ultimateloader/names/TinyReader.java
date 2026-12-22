package io.github.gmwester.ultimateloader.names;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.Arrays;
import java.util.List;

/** Reads Fabric's tables, in both of their formats. */
public final class TinyReader {
    private TinyReader() {}

    public static void read(Reader source, NameTable table) throws IOException {
        BufferedReader in = new BufferedReader(source);
        String header = in.readLine();
        if (header == null) throw new IOException("The name table is empty.");
        List<String> columns = Arrays.asList(header.split("\t"));
        boolean two = columns.get(0).equals("tiny");
        int offset = two ? 3 : 1;
        int official = columns.indexOf("official") - offset;
        int ids = columns.indexOf("intermediary") - offset;
        if (official < 0 || ids < 0) throw new IOException("The name table has an unexpected header: " + header);
        NameTable.ClassNames owner = null;
        for (String line; (line = in.readLine()) != null; ) {
            if (line.isEmpty()) continue;
            String[] p = line.split("\t", -1);
            if (!two) {
                switch (p[0]) {
                    case "CLASS": table.classFor(p[1 + official], Namespace.INTERMEDIARY, p[1 + ids]); break;
                    case "FIELD": NameTable.fieldFor(table.classFor(p[1]), p[3 + official], p[2]).set(Namespace.INTERMEDIARY, p[3 + ids]); break;
                    case "METHOD": NameTable.methodFor(table.classFor(p[1]), p[3 + official], p[2]).set(Namespace.INTERMEDIARY, p[3 + ids]); break;
                    default:
                }
            } else if (p[0].equals("c")) {
                owner = table.classFor(p[1 + official], Namespace.INTERMEDIARY, p[1 + ids]);
            } else if (p.length > 3 && p[0].isEmpty() && owner != null) {
                if (p[1].equals("m")) {
                    NameTable.methodFor(owner, p[3 + official], p[2]).set(Namespace.INTERMEDIARY, p[3 + ids]);
                } else if (p[1].equals("f")) {
                    NameTable.fieldFor(owner, p[3 + official], p[2]).set(Namespace.INTERMEDIARY, p[3 + ids]);
                }
            }
        }
    }
}
