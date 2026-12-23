package io.github.gmwester.ultimateloader.shims;

/** Which way a packet goes, as Forge had it. */
public enum NetworkDirection {
    PLAY_TO_SERVER, PLAY_TO_CLIENT, LOGIN_TO_SERVER, LOGIN_TO_CLIENT;

    public NetworkDirection reply() {
        return this == PLAY_TO_SERVER ? PLAY_TO_CLIENT : this == PLAY_TO_CLIENT ? PLAY_TO_SERVER : this == LOGIN_TO_SERVER ? LOGIN_TO_CLIENT : LOGIN_TO_SERVER;
    }
}
