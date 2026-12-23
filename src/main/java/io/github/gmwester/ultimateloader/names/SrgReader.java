package io.github.gmwester.ultimateloader.names;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;

/** Reads Forge's tables. Their format changed twice over the years. */
public final class SrgReader {
    private SrgReader() {}

    public static void read(Reader source, NameTable table) throws IOException {
        BufferedReader in = new BufferedReader(source);
        NameTable.ClassNames owner = null;
        for (String line; (line = in.readLine()) != null; ) {
            if (line.isEmpty() || line.startsWith("tsrg2 ") || line.startsWith("PK: ") || line.startsWith("\t\t")) continue;
            String[] p = line.trim().split(" ");
            if (line.startsWith("CL: ")) {
                table.classFor(p[1], Namespace.SRG, p[2]);
            } else if (line.startsWith("FD: ")) {
                int slash = p[1].lastIndexOf('/');
                NameTable.fieldFor(table.classFor(p[1].substring(0, slash)), p[1].substring(slash + 1), null)
                        .set(Namespace.SRG, p[2].substring(p[2].lastIndexOf('/') + 1));
            } else if (line.startsWith("MD: ")) {
                int slash = p[1].lastIndexOf('/');
                NameTable.methodFor(table.classFor(p[1].substring(0, slash)), p[1].substring(slash + 1), p[2])
                        .set(Namespace.SRG, p[3].substring(p[3].lastIndexOf('/') + 1));
            } else if (line.charAt(0) != '\t') {
                owner = table.classFor(p[0]);
                // From 1.17 on this file only has numbers for classes, and Forge takes Mojang's names.
                if (!p[1].matches(".*[/$]C_\\d+_(?:$|[$].*)")) table.classFor(p[0], Namespace.SRG, p[1]);
            } else if (p.length > 2 && p[1].startsWith("(")) {
                NameTable.methodFor(owner, p[0], p[1]).set(Namespace.SRG, p[2]);
            } else {
                NameTable.fieldFor(owner, p[0], null).set(Namespace.SRG, p[1]);
            }
        }
    }
}
