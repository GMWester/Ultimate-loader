package io.github.gmwester.ultimateloader.link;

/** Several steps, one after the other. */
public final class Chain extends NameMap {
    private final NameMap[] steps;

    public Chain(NameMap... steps) {
        this.steps = steps;
    }

    @Override
    public String cls(String name) {
        String current = name;
        for (NameMap step : steps) {
            if (current == null) return null;
            current = step.cls(current);
        }
        return current;
    }

    @Override
    public Target method(String owner, String name, String desc) {
        Target current = new Target(owner, name, desc);
        for (NameMap step : steps) {
            if (current == null) return null;
            current = step.method(current.owner, current.name, current.desc);
        }
        return current;
    }

    @Override
    public Target field(String owner, String name, String desc) {
        Target current = new Target(owner, name, desc);
        for (NameMap step : steps) {
            if (current == null) return null;
            current = step.field(current.owner, current.name, current.desc);
        }
        return current;
    }
}
