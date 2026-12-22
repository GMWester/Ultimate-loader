package io.github.gmwester.ultimateloader.host;

/** Which half of the game is starting. */
public enum Side {
    CLIENT,
    SERVER;

    public String key() {
        return this == CLIENT ? "client" : "server";
    }

    /** Whether something meant for "client", "server" or "*" belongs here. */
    public boolean accepts(String wanted) {
        return wanted.equals("*") || wanted.equals(key());
    }
}
