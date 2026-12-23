package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.link.Target;
import java.util.LinkedHashSet;
import java.util.Set;

/** Reads the files in which mods list closed parts of the game they want opened. */
final class AccessRules {
    private AccessRules() {}

    /** Fabric's access wideners and their successor. What no longer exists is left out: the code using it is dealt with on its own. */
    static Set<String> widener(String text, NameMap names) {
        Set<String> open = new LinkedHashSet<>();
        for (String line : text.split("\\R")) {
            int comment = line.indexOf('#');
            String[] p = (comment < 0 ? line : line.substring(0, comment)).trim().split("\\s+");
            if (p.length < 3 || !p[0].matches("(?:transitive-)?(?:accessible|extendable|mutable)")) continue;
            if (p[1].equals("class")) {
                String there = names.cls(p[2]);
                if (there != null) open.add(there);
            } else if (p.length >= 5 && p[1].equals("method")) {
                Target there = names.method(p[2], p[3], p[4]);
                if (there != null) open.add(there.owner + "." + there.name + there.desc);
            } else if (p.length >= 5 && p[1].equals("field")) {
                Target there = names.field(p[2], p[3], p[4]);
                if (there != null) open.add(there.owner + "." + there.name);
            }
        }
        return open;
    }

    /** Forge's and NeoForge's access transformers. */
    static Set<String> transformer(String text, NameMap names) {
        Set<String> open = new LinkedHashSet<>();
        for (String line : text.split("\\R")) {
            int comment = line.indexOf('#');
            String[] p = (comment < 0 ? line : line.substring(0, comment)).trim().split("\\s+");
            if (p.length < 2 || !p[0].matches("(?:public|protected|default|private)(?:[-+]f)?")) continue;
            String owner = p[1].replace('.', '/');
            if (p.length == 2) {
                String there = names.cls(owner);
                if (there != null) open.add(there);
                continue;
            }
            int shape = p[2].indexOf('(');
            // A star opens everything there is, which the code that uses it asks for one by one anyway.
            if (p[2].startsWith("*")) continue;
            Target there = shape < 0 ? names.field(owner, p[2], "I") : names.method(owner, p[2].substring(0, shape), p[2].substring(shape));
            if (there != null) open.add(there.owner + "." + there.name + (shape < 0 ? "" : there.desc));
        }
        return open;
    }
}
