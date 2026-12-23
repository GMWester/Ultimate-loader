# Ultimate Launcher

A Minecraft launcher for the [Ultimate Loader](../../tree/main), a mod loader that translates mods between loaders and
game versions. It is a fork of [Prism Launcher](https://prismlauncher.org) and can do everything Prism can. This project
is not made or supported by Prism's team, so please do not report problems with it to them.

## What is new compared to Prism

- **Ultimate Loader as a mod loader.** Pick it when you add an instance, for any Minecraft version. It runs on top of
  NeoForge, Forge, Fabric or Quilt. The launcher picks the best one for the version, and you can choose another.
- **Mods for every loader and version.** The download window offers them all. The best build of each mod comes first, and
  the others say what they were made for and that they will be translated.
- **What becomes of each mod.** A column in the list of mods says whether a mod runs as is, was translated, lacks parts
  or was left out. Hover over it for the details.
- **No dead ends.** When the game cannot start with a translated mod, that mod is left out the next time. "Try Again" in
  the list of mods gives it another chance.

Not every mod can be translated. Please read what to expect [in the loader's README](../../tree/main).

## Get it

Open the newest successful run of [Build the launcher](../../actions/workflows/build.yml) and scroll down to
**Artifacts**. You have to be signed in to GitHub to download them.

| System | File |
| --- | --- |
| Windows 10 and 11 | `UltimateLauncher-Windows`: an installer, and a zip that runs without installing |
| macOS 13 and later | `UltimateLauncher-macOS` |
| Linux | `UltimateLauncher-Linux`: an AppImage, and a folder that runs from anywhere |

The files are not signed, because that takes certificates that cost money. Windows shows a warning the first time (choose
"More info", then "Run anyway"). On macOS, open the app once with a right click and "Open".

To make a release with these files, push a tag:

```bash
git tag launcher-0.1.0 prism-launcher && git push origin launcher-0.1.0
```

## Signing in

Like Prism, this launcher needs a Microsoft account that owns Minecraft. **Signing in does not work in builds without a
key of their own**, and Prism's key is only for Prism:

1. Register an application at [entra.microsoft.com](https://entra.microsoft.com) for personal Microsoft accounts, as a
   public client that allows the device code flow.
2. Ask Mojang to let it use Minecraft's services. The form is in the article "Java Edition Game Service API Review" on
   [help.minecraft.net](https://help.minecraft.net). They check every new launcher by hand, so this can take a while.
3. Build with `-DLauncher_MSA_CLIENT_ID=<your application id>`, or write it into the launcher's settings under
   Services.

Until then, "Launch Demo" starts the game's own demo without an account.

Mods from CurseForge need a [key from CurseForge](https://console.curseforge.com) as well, entered in the same place.
Modrinth works without one.

## Build it yourself

The same way as Prism: see [Prism's build instructions](https://prismlauncher.org/wiki/development/build-instructions/).
`UltimateLoader.jar` comes with this branch, see [`libraries/ultimateloader`](libraries/ultimateloader/README.md).

## License

GPL-3.0-only, like Prism Launcher, with parts under other licenses. See [COPYING.md](COPYING.md). Prism's own logo and
name are not used here.
