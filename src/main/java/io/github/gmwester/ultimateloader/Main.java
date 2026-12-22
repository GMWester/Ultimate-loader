package io.github.gmwester.ultimateloader;

import io.github.gmwester.ultimateloader.agent.Preparation;
import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.host.Side;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.report.Report;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

/** The command line, and facts about this build. */
public final class Main {
    private static final String HELP = "Start Minecraft with -javaagent:<this file> to use Ultimate Loader.\n"
            + "\n"
            + "To see what would happen to the mods in a game folder, without changing anything:\n"
            + "  scan --game-dir FOLDER --game VERSION --loader LOADER [--loader-version VERSION] [--side client|server] [--json]\n"
            + "LOADER is one of fabric, quilt, forge and neoforge.";

    private Main() {}

    public static String version() {
        String version = Main.class.getPackage() == null ? null : Main.class.getPackage().getImplementationVersion();
        return version == null ? "dev" : version;
    }

    public static void main(String[] args) throws IOException {
        System.exit(run(args, new PrintStream(System.out, true, "UTF-8")));
    }

    /** Returns the exit code: 0 for success, 2 for wrong use. */
    static int run(String[] args, PrintStream out) throws IOException {
        if (args.length == 0 || args[0].equals("help") || args[0].equals("--help")) {
            out.println("Ultimate Loader " + version() + "\n\n" + HELP);
            return 0;
        }
        if (args[0].equals("version") || args[0].equals("--version")) {
            out.println(version());
            return 0;
        }
        if (!args[0].equals("scan")) return wrong(out, "There is no command \"" + args[0] + "\".");
        Map<String, String> options = new HashMap<>();
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("--json")) options.put("--json", "");
            else if (args[i].startsWith("--") && i + 1 < args.length) options.put(args[i], args[++i]);
            else return wrong(out, "\"" + args[i] + "\" is not expected here.");
        }
        for (String needed : new String[] {"--game-dir", "--game", "--loader"}) {
            if (!options.containsKey(needed)) return wrong(out, needed + " is missing.");
        }
        McVersion game = McVersion.parse(options.get("--game"));
        if (game == null) return wrong(out, "\"" + options.get("--game") + "\" is not a Minecraft version.");
        Loader loader = Loader.named(options.get("--loader"));
        if (loader == null) return wrong(out, "\"" + options.get("--loader") + "\" is not a mod loader.");
        Host host = new Host(game, loader, options.getOrDefault("--loader-version", ""),
                "server".equals(options.get("--side")) ? Side.SERVER : Side.CLIENT, Paths.get(options.get("--game-dir")));
        Report report = Preparation.forecast(host);
        out.print(options.containsKey("--json") ? report.toJson() : report.toText());
        return 0;
    }

    private static int wrong(PrintStream out, String what) {
        out.println(what + "\n\n" + HELP);
        return 2;
    }
}
