# Ultimate Loader: design

Date: 2026-12-22
Status: approved in conversation, with one change of scope. The proposal was one Minecraft
version first. The answer was "no make it for all versions", so every version is in scope from
the start.

## Intent

Pick mods by what they do. Which loader a mod was made for, and which Minecraft version, should
be the loader's problem and not the player's. A Prism-based launcher supports this out of the box.

## What "all versions" means here

There are two sides to it.

- **Where you play (the host).** The loader starts on every Minecraft release that has a mod
  loader. There is one loader file, not one per version.
- **What you drop in (the mods).** Any mod file from any loader and version is recognised and
  gets an answer: it runs, it runs with parts missing, or it is left out and the reason is shown.

It does not mean every mod works on every version. Mods call Minecraft's internal code, and that
code changes in every release. Measured from Fabric's public name data, this is the share of
internal functions that still exist in the same form after a jump:

| Jump | Still there |
|---|---|
| 1.20.1 to 1.21.1 | 86.5% |
| 1.16.5 to 1.21.1 | 60.1% |
| 1.16.5 to 1.21.11 | 47.1% |
| 1.21.1 back to 1.20.1 | 75.0% |
| 1.21.11 back to 1.20.1 | 50.6% |

When a mod depends on something Mojang deleted, there is nothing to translate it to. The loader
has to say so instead of hiding it.

## Goals

1. One loader file that starts on every version and in front of every loader.
2. Identify any mod: loader, Minecraft version, id, and what it needs.
3. Run mods across versions, in both directions: older mods on newer versions and newer on older.
4. Run mods across loaders: Fabric and Quilt mods next to Forge and NeoForge mods.
5. Never let one bad mod stop the game, and always explain what happened to each mod.
6. A launcher, on its own branch, where this is a normal choice and not a manual setup.

## Non-goals

- Mods that replace the renderer or ship native code, such as OptiFine. They are recognised and
  reported.
- Bukkit, Spigot and Paper plugins.
- Bypassing game ownership. Sign-in works as it does in Prism.

## Anti-goals

- Changing or deleting the player's mod files.
- Claiming a mod works when part of it was switched off.
- Shipping Minecraft code or Mojang's name tables. They are fetched from official sources on the
  player's own machine.

## Approaches considered

1. **On top of NeoForge, chaining RetroMod and Sinytra Connector.** This was the original
   recommendation. It depends on projects that cover part of the range: RetroMod's hosts start at
   1.20, Connector covers four versions, and NeoForge itself starts at 1.20.1. It cannot meet
   "all versions".
2. **A new loader that replaces the others.** Forge and NeoForge mods depend on hundreds of
   changes those loaders make to the game, different in every version. Rebuilding them for every
   version is not realistic.
3. **A translator that runs before whichever loader the version has.** *Chosen.* It works outside
   the game, so it does not care which version it is. The real Fabric, Forge or NeoForge still
   loads the mods, after they have been rewritten into the form it expects.

Approach 3 does not bundle RetroMod or Connector.

## How it works

The loader is a Java agent: a file Java runs before the game starts. Prism can already attach
agents to an instance, and the official launcher and servers can too.

At each start it:

1. Works out the host: Minecraft version, loader, loader version, client or server.
2. Reads every file in `mods/` and identifies it.
3. Chooses a route for each mod: as is, translate names, translate version, bridge loader, a
   combination, or leave out.
4. Translates what needs it into a cache, keyed by the file's contents, so later starts are quick.
5. Fills a private folder with the result and points the real loader at that folder. `mods/` is
   only ever read.
6. Writes a report for people and one for the launcher, then lets the game start.

If any of this fails, the game starts with the mods that need no translation.

### Translating between versions

Rules written by hand for each version do not scale to a hundred releases, so the main path is
driven by data.

- Fabric's public tables give each class, method and field an id that stays the same from release
  to release (1.14 to 1.21.11). Forge's tables do the same for older versions. From 26.1 the game
  ships with real names.
- A mod's names are converted to those ids at its own version, carried to the host version, then
  converted to the names the host loader uses.
- Where something still exists but changed shape, a small adapter is generated.
- Where something is gone, the reference is replaced with a stand-in that does nothing and
  reports itself, so the rest of the mod can load.
- A short set of hand-written rules covers the changes that affect most mods, such as how items
  are registered.
- Mixins (patches mods make to the game) are checked one by one against the real game file. Ones
  that no longer fit are switched off and listed.

### Translating between loaders

- **Fabric and Quilt mods on Forge or NeoForge:** converted into the form those loaders accept. A
  bridge supplies Fabric's own API and runs the mods' start code while the game still accepts new
  content.
- **Forge mods on NeoForge, and the reverse:** names are moved across, with a bridge for the parts
  that changed.
- **Forge or NeoForge mods on Fabric:** these need Forge's changes to the game, so the launcher
  picks a Forge or NeoForge base when a mod needs one.

### Launcher

A renamed build of Prism Launcher on its own branch, `prism-launcher`.

- "Ultimate Loader" is offered next to Fabric, Forge, NeoForge and Quilt when creating an
  instance, for every version. The base underneath is chosen automatically and can be overridden.
- The mods page shows the result for each mod, with the reason when something is off.
- Mod downloads stop hiding mods made for other loaders or versions. When a proper build for the
  instance exists, that is offered first.
- Worlds are backed up before the first start with newly translated mods.
- Prism's Microsoft and CurseForge keys are removed, as Prism asks of forks. The owner supplies
  their own.

## Constraints

- The loader file has to run on Java 8 through Java 25, because Minecraft versions differ.
- It must not clash with libraries inside the game, so it carries private copies of its few
  dependencies.
- This repository is GPL-2.0 and Prism is GPL-3.0-only. The launcher branch carries Prism's
  license. The loader branch stays free of code that GPL-2.0 cannot include, such as Apache-2.0.

## How we know it works

- Unit tests for each part, on small made-up classes.
- Real servers started for as many Minecraft versions and loaders as possible, each with test mods
  made for a different version or loader. The results table is generated and published, including
  the failures.
- Published mods from Modrinth, with the real success rate written down.
- The launcher built, started and driven, with screenshots.

## Left to the builder

File formats, class layout, cache location, exact wording of messages, and the order in which
versions are tested.
