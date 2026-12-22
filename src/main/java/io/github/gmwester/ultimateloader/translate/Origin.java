package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.version.McVersion;
import io.github.gmwester.ultimateloader.version.Releases;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Works out which version a mod was made for when its description does not say, or says too much. */
public final class Origin {
    private static final Pattern VERSION = Pattern.compile("(?<![\\d.])(?:1\\.(?:\\d|1\\d|2\\d)(?:\\.\\d{1,2})?|2[6-9]\\.\\d(?:\\.\\d)?)(?![\\d])(?!\\.\\d)");
    private static final String[] KINDS = {"class_", "method_", "field_"};

    private Origin() {}

    /** Minecraft versions that appear in a mod's file name or version. */
    public static List<McVersion> hints(String... texts) {
        List<McVersion> found = new ArrayList<>();
        for (String text : texts) {
            Matcher m = VERSION.matcher(text);
            while (m.find()) {
                McVersion version = McVersion.parse(m.group());
                // Many mods number themselves 1.2.3 as well. Something has to set it apart.
                boolean marked = m.start() > 0 && text.substring(0, m.start()).matches("(?s).*(?:mc|MC|minecraft|\\+|[a-zA-Z]{3,}[-_+]).*")
                        || text.substring(m.end()).matches("[-_+]\\d+\\..*");
                boolean own = text.matches("\\Q" + m.group() + "\\E(?:[-+.].*)?");
                if (marked && !own && version.atLeast("1.6") && Releases.all().contains(version) && !found.contains(version)) found.add(version);
            }
        }
        return found;
    }

    /** Fabric hands out ids in rising order, so the highest one a mod uses gives away the earliest version it can be from. */
    public static McVersion earliest(Set<String> ids) {
        int[] highest = new int[KINDS.length];
        for (String id : ids) {
            for (int k = 0; k < KINDS.length; k++) {
                if (id.startsWith(KINDS[k])) highest[k] = Math.max(highest[k], Integer.parseInt(id.substring(KINDS[k].length())));
            }
        }
        if (highest[0] + highest[1] + highest[2] == 0) return null;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(Origin.class.getResourceAsStream("fabric-ids.txt"), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                String[] p = line.split(" ");
                if (line.startsWith("#") || p.length < 4) continue;
                boolean enough = true;
                for (int k = 0; k < KINDS.length; k++) enough &= Integer.parseInt(p[k + 1]) >= highest[k];
                if (enough) return McVersion.parse(p[0]);
            }
        } catch (IOException e) {
            throw new IllegalStateException("The loader file is damaged: fabric-ids.txt", e);
        }
        return null;
    }
}
