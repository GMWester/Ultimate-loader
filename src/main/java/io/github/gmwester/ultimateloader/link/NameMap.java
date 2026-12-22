package io.github.gmwester.ultimateloader.link;

/** Carries names from the game a mod was made for to the game it has to run in. */
public abstract class NameMap {
    /** Returns null when the class is gone. A class that is not the game's comes back unchanged. */
    public abstract String cls(String name);

    /** Returns null when the method is gone. The types in {@code desc} are the source game's. */
    public abstract Target method(String owner, String name, String desc);

    /** Returns null when the field is gone. */
    public abstract Target field(String owner, String name, String desc);

    /** Rewrites the classes inside a type. Those that are gone keep their old name, so that the loss shows. */
    public final String desc(String desc) {
        if (desc.indexOf('L') < 0) return desc;
        StringBuilder out = new StringBuilder(desc.length() + 16);
        for (int i = 0; i < desc.length(); i++) {
            char c = desc.charAt(i);
            if (c != 'L') {
                out.append(c);
                continue;
            }
            int end = desc.indexOf(';', i);
            String name = desc.substring(i + 1, end);
            String mapped = cls(name);
            out.append('L').append(mapped == null ? name : mapped).append(';');
            i = end;
        }
        return out.toString();
    }
}
