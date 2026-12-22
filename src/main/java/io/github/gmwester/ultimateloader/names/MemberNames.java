package io.github.gmwester.ultimateloader.names;

/** One method or field and everything it is called. */
public final class MemberNames {
    final NameTable.ClassNames owner;
    private final String[] names = new String[Namespace.values().length];
    private final String desc;

    MemberNames(NameTable.ClassNames owner, String official, String desc) {
        this.owner = owner;
        this.names[Namespace.OFFICIAL.ordinal()] = official;
        this.desc = desc;
    }

    void set(Namespace namespace, String name) {
        names[namespace.ordinal()] = name;
    }

    /** Things the game never hid have one name everywhere. */
    public String name(Namespace namespace) {
        String name = names[namespace.ordinal()];
        return name != null ? name : names[Namespace.OFFICIAL.ordinal()];
    }

    /** Whether the table lists it under this set of names. */
    public boolean isNamed(Namespace namespace) {
        return names[namespace.ordinal()] != null;
    }

    /** The types involved, in the game file's own names. Null for a field whose source did not say. */
    public String desc() {
        return desc;
    }

    public String owner(Namespace namespace) {
        return owner.name(namespace);
    }

    @Override
    public String toString() {
        return owner.name(Namespace.OFFICIAL) + "." + name(Namespace.OFFICIAL) + desc;
    }
}
