package io.github.gmwester.ultimateloader.agent;

import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.plan.Decision;
import io.github.gmwester.ultimateloader.plan.Route;
import io.github.gmwester.ultimateloader.util.Json;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Remembers how the last start went. When the game crashed before a translated mod was ever part of a world,
 * that mod is left out from then on, so that nobody is locked out of their game. Mods that have been in a
 * world are never taken away, because their blocks and items would go with them.
 */
final class LastStart {
    private static final Pattern FRAME = Pattern.compile("^\\s+at (?:[^(]*/)?([\\w.$]+)\\.([\\w$<>]+)\\(");
    private static final Pattern CAUSE = Pattern.compile("^(?:Caused by: |Exception in thread \"[^\"]*\" )?((?:[\\w$]+\\.)+[\\w$]*(?:Exception|Error|Throwable)[\\w$]*)(:.*)?$");
    /** How loaders and Mixin name a mod in their own messages. */
    private static final Pattern NAMED = Pattern.compile("(?:from mod |for mod |ModID: |Mod ID: '?|provided by '|failed to load mod )([\\w-]*\\w)");

    private final Path gameDir;
    private final Path state;
    private final Path end;
    private final Path list;
    private final String host;
    /** By key, with the reason. */
    private final Map<String, Map<String, Object>> out = new LinkedHashMap<>();
    private final Set<String> good = new TreeSet<>();
    private List<String> tried = new ArrayList<>();
    private long began;
    private int unclear;

    /** @param host what the mods run on. Another host or another build of this loader gives them another chance. */
    LastStart(Path gameDir, String host) {
        this.gameDir = gameDir;
        this.host = host;
        this.state = gameDir.resolve(".ultimate-loader/start.json");
        this.end = gameDir.resolve(".ultimate-loader/end.txt");
        this.list = gameDir.resolve("ultimate-loader/left-out.json");
        try {
            Map<String, Object> json = Json.parseObject(text(state));
            began = ((Number) json.get("began")).longValue();
            unclear = ((Number) json.get("unclear")).intValue();
            for (Object key : (List<?>) json.get("tried")) tried.add(key.toString());
            for (Object key : (List<?>) json.get("good")) good.add(key.toString());
        } catch (IOException | RuntimeException e) {
            began = Long.MAX_VALUE; // there was none
        }
        try {
            for (Object entry : (List<?>) Json.parseObject(text(list)).get("mods")) {
                Map<String, Object> mod = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : ((Map<?, ?>) entry).entrySet()) mod.put(e.getKey().toString(), e.getValue());
                out.put(mod.get("key").toString(), mod);
            }
        } catch (IOException | RuntimeException e) {
            out.clear(); // nothing is left out, or the player has thrown the list away
        }
    }

    static LastStart of(Host host) {
        return new LastStart(host.gameDir.toAbsolutePath(), host.game + " " + host.loader + " " + Translations.build().replaceAll("(?<=^.{8}).+", ""));
    }

    /** Takes the mods on the list out of a plan. */
    void leaveOut(List<Decision> decisions) {
        for (int i = 0; i < decisions.size(); i++) {
            String why = decisions.get(i).route() == Route.TRANSLATE ? leftOut(decisions.get(i)) : null;
            if (why != null) decisions.set(i, decisions.get(i).skippedBecause(why));
        }
    }

    private static String text(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private String key(Decision decision) {
        return decision.file().sha256().substring(0, 24) + " " + host;
    }

    /** Why a mod is left out, for the player, or null. */
    String leftOut(Decision decision) {
        Map<String, Object> entry = out.get(key(decision));
        return entry == null ? null : entry.get("why") + " So it is left out now. To have it tried again, delete it from ultimate-loader/left-out.json.";
    }

    /** Draws conclusions from how the last start ended. */
    void learn(List<Decision> decisions) {
        String evidence = evidence();
        if (evidence == null) return;
        List<Decision> suspects = new ArrayList<>();
        for (Decision decision : decisions) {
            String key = key(decision);
            if (decision.route() == Route.TRANSLATE && tried.contains(key) && !good.contains(key) && !out.containsKey(key)) suspects.add(decision);
        }
        try {
            if (!suspects.isEmpty()) {
                String[] why = new String[1];
                Decision guilty = blame(evidence, suspects, why);
                if (guilty != null) {
                    leaveOut(guilty, why[0]);
                    unclear = 0;
                } else if (++unclear >= 2) {
                    for (Decision decision : suspects) leaveOut(decision, "The game could not start twice in a row, and it is not clear which of the new mods is to blame.");
                    unclear = 0;
                }
                writeList();
            }
            tried = new ArrayList<>();
            write();
            Files.deleteIfExists(end);
        } catch (IOException e) {
            // Then it is tried again, as if nothing had happened.
        }
    }

    private void leaveOut(Decision decision, String why) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("file", decision.file().path().getFileName().toString());
        entry.put("why", why);
        entry.put("key", key(decision));
        out.put(key(decision), entry);
    }

    private void writeList() throws IOException {
        if (out.isEmpty()) return;
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("help", "The game could not start with these mods. Delete an entry, or this file, to have a mod tried again.");
        json.put("mods", new ArrayList<Object>(out.values()));
        Files.createDirectories(list.getParent());
        Files.write(list, Json.write(json).getBytes(StandardCharsets.UTF_8));
    }

    /** Called when everything is ready, right before the game goes on. */
    void begin(List<Decision> decisions) {
        tried = new ArrayList<>();
        for (Decision decision : decisions) {
            if (decision.route() == Route.TRANSLATE) tried.add(key(decision));
        }
        began = System.currentTimeMillis();
        try {
            Files.deleteIfExists(end);
            write();
        } catch (IOException e) {
            // Without it there is nothing to learn from.
        }
    }

    /** Everything has been part of a running world for a while. */
    void good() {
        good.addAll(tried);
        unclear = 0;
        try {
            write();
        } catch (IOException e) {
            // It will be asked again next time.
        }
    }

    private void write() throws IOException {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("began", began);
        json.put("unclear", unclear);
        json.put("tried", new ArrayList<Object>(tried));
        json.put("good", new ArrayList<Object>(good));
        Files.createDirectories(state.getParent());
        Files.write(state, Json.write(json).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Notes down how the program came to its end.
     *
     * @param exit what led to the call that ended it, or null
     * @param error what was thrown and never caught, or null
     */
    void ended(StackTraceElement[] exit, Throwable error) {
        StringWriter text = new StringWriter();
        if (error != null) {
            error.printStackTrace(new PrintWriter(text, true));
        } else if (exit != null) {
            boolean byTheGame = true;
            for (StackTraceElement frame : exit) {
                if (frame.getClassName().startsWith("java.")) continue;
                byTheGame = frame.getClassName().startsWith("net.minecraft.");
                break;
            }
            if (byTheGame) return;
            text.append("ultimateloader.EndedError: It ended the game itself.\n");
            for (StackTraceElement frame : exit) text.append("\tat ").append(frame.toString()).append('\n');
        }
        try {
            if (text.getBuffer().length() > 0 && !Files.exists(end)) Files.write(end, text.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // Then there may still be a crash report.
        }
    }

    /** What the last start left behind when it failed, or null. */
    private String evidence() {
        if (began == Long.MAX_VALUE || tried.isEmpty()) return null;
        Path newest = null;
        long time = began;
        try (DirectoryStream<Path> reports = Files.newDirectoryStream(gameDir.resolve("crash-reports"), "*.txt")) {
            for (Path report : reports) {
                long made = Files.getLastModifiedTime(report).toMillis();
                if (made < time - 1000) continue; // some disks only know seconds
                time = made;
                newest = report;
            }
        } catch (IOException | RuntimeException e) {
            // There are none.
        }
        try {
            return newest != null ? text(newest) : Files.isRegularFile(end) ? text(end) : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** Finds the mod a crash comes from. The deepest cause knows best, and there the place closest to the failure. */
    private static Decision blame(String text, List<Decision> suspects, String[] why) {
        List<String[]> causes = new ArrayList<>(); // the message, then the places
        for (String line : text.split("\\R")) {
            Matcher cause = CAUSE.matcher(line);
            Matcher frame = FRAME.matcher(line);
            if (cause.matches()) {
                if (!line.startsWith("Caused by") && !causes.isEmpty()) break; // what follows is about something else
                causes.add(new String[] {line, ""});
            } else if (frame.find() && !causes.isEmpty()) {
                causes.get(causes.size() - 1)[1] += frame.group(1) + " " + frame.group(2) + "\n";
            }
        }
        Map<Decision, Set<String>> classes = new LinkedHashMap<>();
        for (Decision suspect : suspects) classes.put(suspect, classes(suspect));
        Collections.reverse(causes);
        for (String[] cause : causes) {
            for (Decision suspect : suspects) {
                Matcher named = NAMED.matcher(cause[0]);
                while (named.find()) {
                    if (ids(suspect).contains(named.group(1))) return found(suspect, causes, why);
                }
            }
            for (String place : cause[1].split("\n")) {
                String[] parts = place.split(" ");
                for (Decision suspect : suspects) {
                    boolean own = classes.get(suspect).contains(parts[0].replace('.', '/').replaceAll("\\$.*", ""));
                    for (String id : ids(suspect)) own |= parts.length > 1 && parts[1].contains("$" + id + "$");
                    if (own) return found(suspect, causes, why);
                }
            }
        }
        return null;
    }

    private static Decision found(Decision suspect, List<String[]> causes, String[] why) {
        Matcher cause = CAUSE.matcher(causes.get(0)[0]);
        String message = "";
        if (cause.matches()) {
            String type = cause.group(1).substring(cause.group(1).lastIndexOf('.') + 1);
            message = type + (cause.group(2) == null ? "" : cause.group(2));
        }
        if (message.length() > 200) message = message.substring(0, 200) + "...";
        why[0] = message.startsWith("EndedError") ? "The last time, it ended the game itself while it was starting."
                : "The game crashed while it was starting, and this mod is to blame (" + message + ").";
        return suspect;
    }

    private static Set<String> ids(Decision suspect) {
        Set<String> ids = new LinkedHashSet<>();
        for (ModInfo mod : suspect.file().identities()) ids.add(mod.id);
        return ids;
    }

    private static Set<String> classes(Decision suspect) {
        Set<String> names = new LinkedHashSet<>();
        try (JarSet jar = new JarSet(suspect.file().path())) {
            for (String name : jar.names()) names.add(name.indexOf('$') > 0 ? name.substring(0, name.indexOf('$')) : name);
        }
        return names;
    }
}
