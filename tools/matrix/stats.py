"""Translates many published mods without starting a server, and counts what could not be carried over.

This is how it is decided which hand-written rules are worth having.
"""
import argparse
import collections
import json
import os
import re
import shutil
import subprocess
import tempfile
import zipfile
from pathlib import Path

import games
import mods
import run


def readable(loader, game):
    """Turns Fabric's or Forge's ids for a version into Mojang's names."""
    fabric = loader in ("fabric", "quilt")
    ids, hidden, owner = {}, {}, None
    if fabric:
        with zipfile.ZipFile(games.maven(games.FABRIC, f"net.fabricmc:intermediary:{game}", "-v2")) as z:
            lines = z.read("mappings/mappings.tiny").decode().splitlines()[1:]
        for p in (line.split("\t") for line in lines):
            if p[0] == "c":
                owner = p[1]
                hidden[owner] = p[2]
            elif p[1] in ("m", "f"):
                ids[(owner, p[3], p[1])] = p[4]
    else:
        with zipfile.ZipFile(games.maven(games.FORGE, f"de.oceanlabs.mcp:mcp_config:{game}", extension="zip")) as z:
            lines = z.read("config/joined.tsrg").decode().splitlines()
        for line in lines:
            p = line.strip().split(" ")
            if not line.startswith("\t"):
                owner = p[0]
                hidden[owner] = p[1]
            elif not line.startswith("\t\t"):
                method = len(p) > 2 and p[1].startswith("(")
                ids[(owner, p[0], "m" if method else "f")] = p[2] if method else p[1]
    classes, members, owner = {}, {}, None
    for line in games.download(game, "client_mappings").read_text().splitlines():
        if line.startswith("#"):
            continue
        left, right = line.strip().split(" -> ")
        if not line.startswith(" "):
            owner = right.rstrip(":").replace(".", "/")
            if owner in hidden:
                classes[hidden[owner]] = left.replace(".", "/")
        else:
            method = "(" in left
            name = left.split("(")[0].split(" ")[-1]
            known = ids.get((owner, right, "m" if method else "f"))
            if known:
                members[known] = name

    def translate(text):
        if fabric:
            text = re.sub(r"net/minecraft/class_[\d$a-z_]+", lambda m: classes.get(m.group(0), m.group(0)), text)
            return re.sub(r"(?:method|field)_\d+", lambda m: members.get(m.group(0), m.group(0)), text)
        return re.sub(r"\b(?:[mf]_\d+_|(?:func|field)_\d+_[A-Za-z]+_?)", lambda m: members.get(m.group(0), m.group(0)), text)
    return translate


def prepare(target, files, java=None):
    """Runs only the preparation, and returns (report, details by file name)."""
    base, java_version, version, command = games.install(*target)
    folder = Path(tempfile.mkdtemp(prefix="stats-", dir=games.WORK / "runs"))
    (folder / "mods").mkdir()
    for file in files:
        shutil.copy(file, folder / "mods")
    # Forge's files are filed under both versions, and the loader itself goes by the second.
    side = f"game={target[1]},loader={target[0]},loaderVersion={version.removeprefix(target[1] + '-')},side=server"
    class_path = command[1] if command[0] == "-cp" else os.pathsep.join(str(j) for j in base.glob("libraries/**/*.jar"))
    done = subprocess.run([f"{games.JAVA[java or max(java_version, 17)]}/bin/java", "-Xmx2G", f"-Dultimateloader.cache={games.WORK / 'loader-cache'}",
                           f"-javaagent:{run.LOADER_JAR}={side}", "-cp", class_path + os.pathsep + str(run.LOADER_JAR),
                           "io.github.gmwester.ultimateloader.Main", "version"], cwd=folder, capture_output=True, text=True, timeout=600)
    (folder / "output.txt").write_text(done.stdout + done.stderr)
    report = json.loads((folder / "ultimate-loader/report.json").read_text())
    details = [json.loads(f.read_text()) for f in (folder / ".ultimate-loader/cache").glob("*.json")]
    return report, details, folder


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source")
    parser.add_argument("target")
    parser.add_argument("--count", type=int, default=30)
    parser.add_argument("--top", type=int, default=45)
    parser.add_argument("--kind", default="")
    o = parser.parse_args()
    source, target = tuple(o.source.split(":")), tuple(o.target.split(":"))
    (games.WORK / "runs").mkdir(parents=True, exist_ok=True)
    chosen = [p for p in mods.popular(*source, o.count) if p[0] != "fabric-api"]
    report, details, folder = prepare(target, [mods.file_of(v) for _, v in chosen])
    print(dict(collections.Counter(m["status"] for m in report["mods"])), folder)
    for m in report["mods"]:
        if m["status"] == "skipped":
            print("  left out:", m["file"], "; ".join(m["notes"])[:200])
    try:
        clear = readable(*source) if not source[1].startswith("26.") else str
    except Exception as e:
        print("names stay as they are:", repr(e))
        clear = str
    in_mods = collections.Counter()
    for mod in details:
        in_mods.update({re.sub(r" x\d+$", "", line) for line in mod["details"]})
    totals = collections.Counter(line.split(" ")[0] for line in in_mods)
    print("different things:", dict(totals))
    shares = sorted(mod.get("share", 100) for mod in details if mod["status"] != "SKIPPED")
    print("share of what each mod uses that is there:", shares, "average", round(sum(shares) / max(1, len(shares)), 1))
    shown = [(line, n) for line, n in in_mods.most_common() if line.startswith(o.kind) and not line.startswith(("fitted", "method ", "mixin "))]
    for line, n in shown[:o.top]:
        print(f"{n:>3}  {clear(line)[:210]}")
