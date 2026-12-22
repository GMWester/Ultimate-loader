package io.github.gmwester.ultimateloader;

/** The command line, and facts about this build. */
public final class Main {
    private Main() {}

    public static String version() {
        String version = Main.class.getPackage() == null ? null : Main.class.getPackage().getImplementationVersion();
        return version == null ? "dev" : version;
    }

    public static void main(String[] args) {
        System.out.println("Ultimate Loader " + version());
        System.out.println("Start Minecraft with -javaagent:<this file> to use it.");
    }
}
