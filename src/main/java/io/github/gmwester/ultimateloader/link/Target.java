package io.github.gmwester.ultimateloader.link;

/** Where a method or field ended up, as it is declared there. */
public final class Target {
    public final String owner;
    public final String name;
    public final String desc;

    public Target(String owner, String name, String desc) {
        this.owner = owner;
        this.name = name;
        this.desc = desc;
    }

    @Override
    public String toString() {
        return owner + "." + name + desc;
    }
}
