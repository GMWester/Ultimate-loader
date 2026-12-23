package io.github.gmwester.ultimateloader.bridge;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.loader.api.MappingResolver;

/** For mods that ask Fabric what something is called while the game runs. */
public final class Names implements MappingResolver {
    public static final Names INSTANCE = new Names();

    /** Fabric's id to the name used here. Read when the first mod asks. */
    private Map<String, String> known;

    private Names() {}

    private synchronized String find(String id) {
        if (known == null) {
            known = new HashMap<>();
            for (String line : FabricMods.lines("/ultimateloader/fabric/names.txt")) {
                int tab = line.indexOf('\t');
                known.put(line.substring(0, tab), line.substring(tab + 1));
            }
        }
        return known.get(id);
    }

    @Override
    public Collection<String> getNamespaces() {
        return Arrays.asList("official", "intermediary");
    }

    @Override
    public String getCurrentRuntimeNamespace() {
        return "intermediary";
    }

    @Override
    public String mapClassName(String namespace, String name) {
        String found = find(name.replace('.', '/'));
        return found == null ? name : found.replace('/', '.');
    }

    @Override
    public String unmapClassName(String namespace, String name) {
        String wanted = name.replace('.', '/');
        find("");
        for (Map.Entry<String, String> entry : known.entrySet()) {
            if (entry.getValue().equals(wanted)) return entry.getKey().replace('/', '.');
        }
        return name;
    }

    @Override
    public String mapFieldName(String namespace, String owner, String name, String descriptor) {
        String found = find(name);
        return found == null ? name : found;
    }

    @Override
    public String mapMethodName(String namespace, String owner, String name, String descriptor) {
        String found = find(name);
        return found == null ? name : found;
    }
}
