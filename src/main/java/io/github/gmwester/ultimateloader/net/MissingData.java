package io.github.gmwester.ultimateloader.net;

import java.io.IOException;

/** Something had to be downloaded and could not be. The message is for the player. */
public final class MissingData extends IOException {
    private static final long serialVersionUID = 1;

    public MissingData(String message, Throwable cause) {
        super(message, cause);
    }
}
