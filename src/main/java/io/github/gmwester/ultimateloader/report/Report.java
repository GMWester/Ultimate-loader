package io.github.gmwester.ultimateloader.report;

import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.util.Json;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What happened to each mod, for the player and for the launcher. */
public final class Report {
    /** Raised when the launcher would misread the file. */
    private static final int FORMAT = 1;

    public static final class Entry {
        public final String file;
        public final long size;
        public final String id;
        public final String name;
        public final String version;
        public final String loader;
        public final String madeFor;
        public final Status status;
        public final List<String> notes;

        public Entry(String file, long size, String id, String name, String version, String loader, String madeFor,
                Status status, List<String> notes) {
            this.file = file;
            this.size = size;
            this.id = id;
            this.name = name;
            this.version = version;
            this.loader = loader;
            this.madeFor = madeFor;
            this.status = status;
            this.notes = Collections.unmodifiableList(new ArrayList<>(notes));
        }
    }

    private final String version;
    private final Host host;
    private final List<Entry> entries = new ArrayList<>();
    private final List<String> remarks = new ArrayList<>();
    private boolean forecast;

    public Report(String version, Host host) {
        this.version = version;
        this.host = host;
    }

    public void add(Entry entry) {
        entries.add(entry);
    }

    /** Something about the whole start and not one mod. */
    public void remark(String text) {
        remarks.add(text);
    }

    /** Marks this as what is expected to happen, as opposed to what did. */
    public void setForecast() {
        forecast = true;
    }

    public List<Entry> entries() {
        return entries;
    }

    public String toJson() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("format", FORMAT);
        root.put("version", version);
        root.put("forecast", forecast);
        Map<String, Object> on = new LinkedHashMap<>();
        on.put("game", host.game.toString());
        on.put("loader", host.loader.title);
        on.put("loaderVersion", host.loaderVersion);
        on.put("side", host.side.key());
        root.put("host", on);
        root.put("remarks", remarks);
        List<Object> mods = new ArrayList<>();
        for (Entry entry : entries) {
            Map<String, Object> mod = new LinkedHashMap<>();
            mod.put("file", entry.file);
            mod.put("size", entry.size);
            mod.put("id", entry.id);
            mod.put("name", entry.name);
            mod.put("version", entry.version);
            mod.put("loader", entry.loader);
            mod.put("madeFor", entry.madeFor);
            mod.put("status", entry.status.key());
            mod.put("notes", entry.notes);
            mods.add(mod);
        }
        root.put("mods", mods);
        return Json.write(root);
    }

    public String toText() {
        StringBuilder text = new StringBuilder();
        text.append("Ultimate Loader ").append(version).append(" on ").append(host.loader.title).append(' ')
                .append(host.loaderVersion).append(", Minecraft ").append(host.game).append('\n');
        for (String remark : remarks) {
            text.append(remark).append('\n');
        }
        for (Status status : Status.values()) {
            List<Entry> group = new ArrayList<>();
            for (Entry entry : entries) {
                if (entry.status == status) group.add(entry);
            }
            if (group.isEmpty()) continue;
            text.append('\n').append(status.title).append(": ").append(group.size()).append('\n');
            for (Entry entry : group) {
                text.append("  ").append(entry.name.isEmpty() ? entry.id.isEmpty() ? entry.file : entry.id : entry.name);
                if (!entry.version.isEmpty()) text.append(' ').append(entry.version);
                if (status != Status.NATIVE && !entry.loader.isEmpty()) {
                    text.append(", made for ").append((entry.loader + " " + entry.madeFor).trim());
                }
                text.append('\n');
                for (String note : entry.notes) {
                    text.append("    - ").append(note).append('\n');
                }
            }
        }
        return text.toString();
    }
}
