# Ultimate Loader

`UltimateLoader.jar` is what the launcher attaches to every instance that uses the Ultimate Loader. It is developed on
another branch of this repository and under its own license (GPL-2.0, see the `LICENSE` file there). The launcher only
starts it as a separate Java agent.

This build is from commit `1b18110` of the loader. To replace it:

1. Check out the loader and run `./gradlew loaderJar`, or `gradle loaderJar`.
2. Copy `build/libs/ultimate-loader-0.1.0.jar` over `UltimateLoader.jar` and write its commit in here.

To try another build without changing this folder, configure the launcher with
`-DLauncher_ULTIMATE_LOADER_JAR=/path/to/loader.jar`.
