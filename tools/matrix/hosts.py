"""Starts one small mod on every Minecraft release that has a mod loader.

A sweep tries many mods on one version. This is the other direction: one mod, everywhere.
Starting a Minecraft server means accepting the Minecraft EULA (https://aka.ms/MinecraftEULA),
so --accept-eula has to be given.
"""
import argparse
import json
from concurrent.futures import ThreadPoolExecutor, as_completed

import games
import mods
import sweep


def hosts(loaders, first, last=None):
    """Every (loader, game) from one release on."""
    every = games.releases()
    chosen = every[every.index(first):every.index(last) + 1 if last else None]
    return [(loader, game) for game in chosen for loader in loaders if games.loader_version(loader, game)]


def one(slug, version, source, target, seconds):
    try:
        if games.install(*target) is None:
            return None
        return sweep.one(slug, version, source, target, seconds)
    except Exception as e:  # one version that cannot be set up must not end the round
        return {"mod": slug, "from": ":".join(source), "to": ":".join(target), "outcome": "no test", "why": f"{type(e).__name__}: {e}"}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", help="loader:version the mod was made for")
    parser.add_argument("--mod", default="appleskin")
    parser.add_argument("--loaders", default="fabric,forge,neoforge")
    parser.add_argument("--first", default="1.14.4")
    parser.add_argument("--last")
    parser.add_argument("--only", help="loader:version,... instead of all of them")
    parser.add_argument("--seconds", type=int, default=110)
    parser.add_argument("--jobs", type=int, default=3)
    parser.add_argument("--save", help="add the results to this file")
    parser.add_argument("--accept-eula", action="store_true", required=True)
    o = parser.parse_args()
    (games.WORK / "runs").mkdir(parents=True, exist_ok=True)
    source = tuple(o.source.split(":"))
    version = mods.version_for(o.mod, *source)
    chosen = [tuple(h.split(":")) for h in o.only.split(",")] if o.only else hosts(o.loaders.split(","), o.first, o.last)
    with ThreadPoolExecutor(o.jobs) as pool:
        for done in as_completed([pool.submit(one, o.mod, version, source, target, o.seconds) for target in chosen]):
            r = done.result()
            if r is None:
                continue
            print(f"{r['to']:<20}{r['outcome']:<22}{r.get('share', 0):>4}% {r.get('seconds') or 0:>6} s  {(r['why'] or '')[:200]}", flush=True)
            if o.save:
                with open(o.save, "a") as f:
                    f.write(json.dumps(r) + "\n")
