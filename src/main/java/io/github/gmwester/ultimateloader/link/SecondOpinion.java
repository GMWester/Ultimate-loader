package io.github.gmwester.ultimateloader.link;

/** Asks another way when the first finds nothing. */
public final class SecondOpinion extends NameMap {
    private final NameMap first;
    private final NameMap second;

    public SecondOpinion(NameMap first, NameMap second) {
        this.first = first;
        this.second = second;
    }

    @Override
    public String cls(String name) {
        String found = first.cls(name);
        return found != null ? found : second.cls(name);
    }

    @Override
    public Target method(String owner, String name, String desc) {
        Target found = first.method(owner, name, desc);
        return found != null ? found : second.method(owner, name, desc);
    }

    @Override
    public Target field(String owner, String name, String desc) {
        Target found = first.field(owner, name, desc);
        return found != null ? found : second.field(owner, name, desc);
    }
}
