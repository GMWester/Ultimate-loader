package io.github.gmwester.ultimateloader.translate;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What had to be given up or guessed while translating one mod. */
public final class Notes {
    public enum Kind {
        /** A call into the game that has nowhere to go. */
        CALL("call into the game has no equivalent here and does nothing", "calls into the game have no equivalent here and do nothing"),
        /** A call whose arguments changed, filled in as well as possible. */
        FITTED("call into the game changed shape and was adapted", "calls into the game changed shape and were adapted"),
        FIELD("game value it reads no longer exists", "game values it reads no longer exist"),
        CLASS("part of the game it builds on no longer exists", "parts of the game it builds on no longer exist"),
        /** A method that could not be made valid and was emptied. */
        METHOD("piece of its own code could not be carried over and is switched off",
                "pieces of its own code could not be carried over and are switched off"),
        MIXIN("change it makes to the game does not fit this version and is switched off",
                "changes it makes to the game do not fit this version and are switched off"),
        ABSTRACT("new duty the game expects of it is left empty", "new duties the game expects of it are left empty");

        private final String one;
        private final String many;

        Kind(String one, String many) {
            this.one = one;
            this.many = many;
        }
    }

    private final Map<Kind, Map<String, Integer>> found = new EnumMap<>(Kind.class);
    private final List<String> remarks = new ArrayList<>();
    private int uses;
    private int losses;

    /** @param what the thing itself, for whoever looks into it */
    public void add(Kind kind, String what) {
        found.computeIfAbsent(kind, k -> new LinkedHashMap<>()).merge(what, 1, Integer::sum);
    }

    /** The mod reaches for something of the game, or of the loader it was made for. */
    public void used() {
        uses++;
    }

    /** What it reached for is not here. */
    public void lost() {
        losses++;
    }

    /** How much of what the mod reaches for is here, in percent. Only 100 when nothing at all is missing. */
    public int share() {
        return uses == 0 ? 100 : (int) Math.floor(100.0 * (uses - Math.min(uses, losses)) / uses);
    }

    /** A sentence for the player about something that is not a count. */
    public void remark(String text) {
        if (!remarks.contains(text)) remarks.add(text);
    }

    /** How many different things of a kind there are. */
    public int count(Kind kind) {
        Map<String, Integer> things = found.get(kind);
        return things == null ? 0 : things.size();
    }

    public boolean isEmpty() {
        return found.isEmpty() && remarks.isEmpty();
    }

    /** Whether something the mod wanted is not going to happen. An adapted call alone is not a loss. */
    public boolean hasLosses() {
        for (Kind kind : found.keySet()) {
            if (kind != Kind.FITTED) return true;
        }
        return !remarks.isEmpty();
    }

    public void addAll(Notes other) {
        for (Map.Entry<Kind, Map<String, Integer>> kind : other.found.entrySet()) {
            for (String what : kind.getValue().keySet()) add(kind.getKey(), what);
        }
        for (String remark : other.remarks) remark(remark);
        uses += other.uses;
        losses += other.losses;
    }

    /** For the player: what is missing, without names nobody can read. */
    public List<String> forPlayer() {
        List<String> lines = new ArrayList<>(remarks);
        if (losses > 0) lines.add("About " + share() + "% of what it uses of the game is here.");
        for (Kind kind : Kind.values()) {
            int count = count(kind);
            if (count > 0) lines.add(count == 1 ? "1 " + kind.one + "." : count + " " + kind.many + ".");
        }
        return lines;
    }

    /** For whoever wants to fix it: every single thing. */
    public List<String> details() {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<Kind, Map<String, Integer>> kind : found.entrySet()) {
            for (Map.Entry<String, Integer> what : kind.getValue().entrySet()) {
                lines.add(kind.getKey().name().toLowerCase(java.util.Locale.ROOT) + " " + what.getKey()
                        + (what.getValue() > 1 ? " x" + what.getValue() : ""));
            }
        }
        return lines;
    }

    @Override
    public String toString() {
        return forPlayer() + " " + details();
    }
}
