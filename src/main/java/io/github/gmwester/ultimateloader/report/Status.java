package io.github.gmwester.ultimateloader.report;

/** How a mod ended up. */
public enum Status {
    NATIVE("Runs as is"),
    TRANSLATED("Translated"),
    PARTIAL("Translated, with parts missing"),
    SKIPPED("Left out");

    public final String title;

    Status(String title) {
        this.title = title;
    }

    public String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
