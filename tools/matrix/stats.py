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


def readable(game):
    """Fabric's ids for a version, with Mojang's names for them."""
    names, hidden, owner = {}, {}, None
    with zipfile.ZipFile(games.maven(games.FABRIC, f"net.fabricmc:intermediary:{game}", "-v2")) as z:
        for line in z.read("mappings/mappings.tiny").decode().splitlines()[1:]:
            p = line.split("\t")
            if p[0] == "c":
                owner = p[1]
                hidden[owner] = p[2]
            elif p[1] in ("m", "f"):
                names[(owner, p[3], p[1])] = p[4]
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
            known = names.get((owner, right, "m" if method else "f"))
            if known:
                members[known] = name
    def translate(text):
        text = re.sub(r"net/minecraft/class_[\d$a-z_]+", lambda m: classes.get(m.group(0), m.group(0)), text)
        return re.sub(r"(?:method|field)_\d+", lambda m: members.get(m.group(0), m.group(0)), text)
    return translate


def prepare(target, files, java=None):
    """Runs only the preparation, and returns (report, details by file name)."""
    base, java_version, version, command = games.install(*target)
    folder = Path(tempfile.mkdtemp(prefix="stats-", dir=games.WORK / "runs"))
    (folder / "mods").mkdir()
    for file in files:
        shutil.copy(file, folder / "mods")
    side = f"game={target[1]},loader={target[0]},loaderVersion={version},side=server"
    class_path = command[1] if command[0] == "-cp" else os.pathsep.join(str(j) for j in base.glob("libraries/**/*.jar"))
    done = subprocess.run([f"{games.JAVA[java or max(java_version, 17)]}/bin/java", "-Xmx3G", f"-Dultimateloader.cache={games.WORK / 'loader-cache'}",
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
        clear = readable(source[1]) if source[0] in ("fabric", "quilt") and source[1] != "26.1" else str
    except Exception:
        clear = str
    in_mods = collections.Counter()
    for mod in details:
        in_mods.update({re.sub(r" x\d+$", "", line) for line in mod["details"]})
    totals = collections.Counter(line.split(" ")[0] for line in in_mods)
    print("different things:", dict(totals))
    shown = [(line, n) for line, n in in_mods.most_common() if line.startswith(o.kind) and not line.startswith(("fitted", "method ", "mixin "))]
    for line, n in shown[:o.top]:
        print(f"{n:>3}  {clear(line)[:210]}")
