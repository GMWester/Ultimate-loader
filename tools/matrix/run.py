"""Starts a real server with Ultimate Loader and a set of mods, and says what happened.

Starting a Minecraft server means accepting the Minecraft EULA (https://aka.ms/MinecraftEULA),
so --accept-eula has to be given.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import signal
import subprocess
import tempfile
import time
from pathlib import Path

import games

BUILT = Path(__file__).resolve().parents[2] / "build/libs/ultimate-loader-0.1.0.jar"
PORTS = iter(range(26000, 60000))
SETTINGS = """level-type={flat}
generate-structures=false
online-mode=false
spawn-protection=0
max-tick-time=-1
view-distance=3
simulation-distance=3
sync-chunk-writes=false
server-port={port}
enable-query=false
enable-rcon=false
server-ip=127.0.0.1
"""


def loader_jar():
    """A copy of the built file, so that a new build does not change it under a running game."""
    copy = games.WORK / "loader" / (hashlib.sha1(BUILT.read_bytes()).hexdigest()[:16] + ".jar")
    if not copy.exists():
        copy.parent.mkdir(parents=True, exist_ok=True)
        part = copy.with_suffix(f".{os.getpid()}.part")
        shutil.copy(BUILT, part)
        part.replace(copy)
    return copy


LOADER_JAR = loader_jar()


def start(loader, game, mods, seconds=90, agent=True, java=None, port=None, extra=(), commands=(), keep=None):
    """Returns a dict: ok, why, log, report, started. A server that says "Done" and then stops cleanly is ok. "started" are the classes that were put to use."""
    installed = games.install(loader, game)
    if installed is None:
        return {"ok": None, "why": "no such loader for this version", "log": "", "report": None, "started": set()}
    base, java_version, version, command = installed
    folder = Path(keep) if keep else Path(tempfile.mkdtemp(prefix=f"{loader}-{game}-", dir=games.WORK / "runs"))
    if keep:
        shutil.rmtree(folder, ignore_errors=True)
        folder.mkdir(parents=True)
    # Loaders with an installer expect their files next to the game, so the installation is linked in.
    for entry in base.iterdir():
        if entry.name not in ("mods", "world", "logs", "config") and not entry.name.startswith("installed-"):
            (folder / entry.name).symlink_to(entry)
    (folder / "mods").mkdir(exist_ok=True)
    for mod in mods:
        shutil.copy(mod, folder / "mods")
    (folder / "eula.txt").write_text("eula=true\n")
    flat = "flat" if games.releases().index(game) >= games.releases().index("1.16") else "FLAT"
    port = port or 20000 + (os.getpid() * 7 + int(time.time() * 1000)) % 30000
    (folder / "server.properties").write_text(SETTINGS.format(port=port, flat=flat))
    home = games.JAVA[java or java_version]
    # Java itself says which classes were put to use. That does not depend on what any loader claims.
    used = folder / "used-classes.txt"
    extra = [*extra, *(["-XX:+UnlockDiagnosticVMOptions", "-XX:+TraceClassLoading", "-XX:+LogVMOutput", "-XX:-DisplayVMOutput", f"-XX:LogFile={used}"]
                       if (java or java_version) == 8 else [f"-Xlog:class+init=info:file={used}:none:filecount=0"])]
    arguments = [f"{home}/bin/java", "-Xmx1200M", "-Xms256M", "-Dultimateloader.cache=" + str(games.WORK / "loader-cache"), *extra]
    if agent:
        arguments.append(f"-javaagent:{LOADER_JAR}")
    arguments += command + ["nogui"]
    log_file = folder / "output.txt"
    began = time.time()
    with open(log_file, "w") as out:
        process = subprocess.Popen(arguments, cwd=folder, stdin=subprocess.PIPE, stdout=out, stderr=subprocess.STDOUT, start_new_session=True)
        why, done_at, exited = "", None, None
        while time.time() - began < seconds:
            time.sleep(0.4)
            text = log_file.read_text(errors="replace")
            exited = process.poll()
            if exited is not None:
                break
            if done_at is None and re.search(r"Done \([\d.,]+ ?m?s\)!", text):
                done_at = time.time() - began
                for line in [*commands, "stop"]:
                    process.stdin.write((line + "\n").encode())
                    process.stdin.flush()
                    time.sleep(0.3)
        if exited is None:
            os.killpg(process.pid, signal.SIGKILL)
            process.wait()
            why = f"still running after {seconds} s" if done_at else f"not started after {seconds} s"
    text = log_file.read_text(errors="replace")
    if done_at is None and not why:
        why = cause(text)
    report_file = folder / "ultimate-loader/report.json"
    report = json.loads(report_file.read_text()) if report_file.exists() else None
    started = set()
    if used.exists():
        started = {name.replace("/", ".") for name in re.findall(r"(?:Initializing '|\[Loaded )([\w/.$]+)", used.read_text(errors="replace"))}
        used.unlink()
    return {"started": started, "ok": done_at is not None and not why, "why": why, "seconds": round(done_at or 0, 1), "log": text, "report": report,
            "folder": str(folder), "loaderVersion": version}


def cause(text):
    """The most telling line of a failed start."""
    lines = text.splitlines()
    for pattern in (r"Caused by: .*", r"[\w.$]+(?:Error|Exception): .*", r"(?i).*\b(?:error|failed|incompatible)\b.*"):
        found = [m.group(0).strip() for line in lines if (m := re.search(pattern, line))]
        if found:
            return found[-1][:300]
    return (lines[-1] if lines else "no output")[:300]


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("target", help="loader:version, for example fabric:1.21.1")
    parser.add_argument("mods", nargs="*")
    parser.add_argument("--accept-eula", action="store_true", required=True)
    parser.add_argument("--without-agent", action="store_true")
    parser.add_argument("--seconds", type=int, default=90)
    parser.add_argument("--java", type=int)
    parser.add_argument("--keep", help="folder to run in, emptied first")
    parser.add_argument("--command", action="append", default=[])
    parser.add_argument("--grep", help="also print log lines that match")
    options = parser.parse_args()
    (games.WORK / "runs").mkdir(parents=True, exist_ok=True)
    result = start(*options.target.split(":"), options.mods, options.seconds, not options.without_agent, options.java, keep=options.keep,
                   commands=options.command)
    print(options.target, "OK" if result["ok"] else "FAILED", f"{result.get('seconds', 0)} s", result["why"])
    for mod in (result["report"] or {}).get("mods", []):
        print("  ", mod["status"], mod["file"], "; ".join(mod["notes"])[:400])
    if options.grep:
        for line in result["log"].splitlines():
            if re.search(options.grep, line):
                print("   |", line[:240])
    print("   ", result["folder"])
