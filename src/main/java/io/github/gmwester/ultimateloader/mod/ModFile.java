package io.github.gmwester.ultimateloader.mod;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** One file from the mods folder. */
public final class ModFile {
    private final Path path;
    private final String sha256;
    private final List<ModInfo> identities;
    private final Map<String, String> manifest;
    private final String problem;

    ModFile(Path path, String sha256, List<ModInfo> identities, Map<String, String> manifest, String problem) {
        this.path = path;
        this.sha256 = sha256;
        this.identities = Collections.unmodifiableList(identities);
        this.manifest = manifest;
        this.problem = problem;
    }

    public Path path() {
        return path;
    }

    public String fileName() {
        return path.getFileName().toString();
    }

    public String sha256() {
        return sha256;
    }

    /** One entry for each loader this file was made for. Empty for a plain library. */
    public List<ModInfo> identities() {
        return identities;
    }

    /** The main section of the jar's manifest. */
    public Map<String, String> manifest() {
        return manifest;
    }

    /** Why the file cannot be used, in words for the player, or null when it can. */
    public String problem() {
        return problem;
    }

    @Override
    public String toString() {
        return fileName();
    }
}
