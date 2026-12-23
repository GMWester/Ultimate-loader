"""Fetches real Minecraft servers and mod loaders from their official sources, for testing.

Nothing from here ends up in the repository: everything goes to a work folder that git ignores.
"""
import hashlib
import json
import os
import shutil
import subprocess
import threading
import time
import urllib.error
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

WORK = Path(os.environ.get("MATRIX_WORK", Path(__file__).parent / "work"))
FABRIC = "https://maven.fabricmc.net/"
QUILT = "https://maven.quiltmc.org/repository/release/"
NEOFORGE = "https://maven.neoforged.net/releases/"
FORGE = "https://maven.minecraftforge.net/"
MOJANG = "https://libraries.minecraft.net/"
JAVA = {8: "/usr/lib/jvm/java-8-openjdk-amd64", 17: "/usr/lib/jvm/java-17-openjdk-amd64",
        21: "/usr/lib/jvm/java-21-openjdk-amd64", 25: "/usr/lib/jvm/java-25-openjdk-amd64"}
_locks, _locks_guard = {}, threading.Lock()


def fetch(url, name=None, sha1=None):
    """Downloads once and returns the local file."""
    file = WORK / "cache" / (name or url.split("://", 1)[1])
    with _locks_guard:
        lock = _locks.setdefault(str(file), threading.Lock())
    with lock:
        if file.exists() and (sha1 is None or hashlib.sha1(file.read_bytes()).hexdigest() == sha1):
            return file
        file.parent.mkdir(parents=True, exist_ok=True)
        for attempt in range(4):
            try:
                request = urllib.request.Request(url, headers={"User-Agent": "mod-loader-tests/1.0"})
                with urllib.request.urlopen(request, timeout=60) as answer:
                    content = answer.read()
                break
            except urllib.error.HTTPError as e:
                if e.code == 404 or attempt == 3:
                    raise
            except OSError:
                if attempt == 3:
                    raise
            time.sleep(2 * (attempt + 1))
        if sha1 and hashlib.sha1(content).hexdigest() != sha1:
            raise ValueError(f"wrong content from {url}")
        part = file.with_name(file.name + ".part")
        part.write_bytes(content)
        part.replace(file)
        return file


def maven(repository, coordinates, suffix="", extension="jar"):
    group, artifact, version = coordinates.split(":")[:3]
    classifier = "".join("-" + c for c in coordinates.split(":")[3:]) + suffix
    path = f"{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}{classifier}.{extension}"
    return fetch(repository + path)


def manifest():
    return json.loads(fetch("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json").read_text())


def version_json(game):
    entry = next(v for v in manifest()["versions"] if v["id"] == game)
    return json.loads(fetch(entry["url"], sha1=entry["sha1"]).read_text())


def download(game, what):
    """what: client, server, client_mappings or server_mappings. None when that version has no such file."""
    entry = version_json(game)["downloads"].get(what)
    if not entry:
        return None
    extension = "txt" if "mappings" in what else "jar"
    # Old descriptions name launcher.mojang.com. Mojang offers the same files here.
    return fetch(entry["url"].replace("//launcher.mojang.com/", "//piston-data.mojang.com/"), f"game/{game}/{what}.{extension}", entry["sha1"])


def java_for(game):
    """The Java version a game asks for, rounded up to one that is installed here."""
    wanted = version_json(game).get("javaVersion", {}).get("majorVersion", 8)
    return next(v for v in sorted(JAVA) if v >= wanted)


def releases():
    return [v["id"] for v in manifest()["versions"] if v["type"] == "release"][::-1]


def server_class_path(game):
    """The server and its libraries. Since 1.18 the server file is a wrapper around both."""
    jar = download(game, "server")
    with zipfile.ZipFile(jar) as z:
        inner = [n for n in z.namelist() if n.startswith("META-INF/versions/") and n.endswith(".jar")]
        if not inner:
            return [jar]
        out = WORK / "cache" / "unpacked" / game
        done = out / "done"
        names = inner + [n for n in z.namelist() if n.startswith("META-INF/libraries/") and n.endswith(".jar")]
        if not done.exists():
            for name in names:
                target = out / Path(name).relative_to("META-INF")
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(z.read(name))
            done.write_text("")
        return [out / Path(n).relative_to("META-INF") for n in names]


def newest(repository, coordinates, wanted):
    """The newest version in a Maven repository that passes a test."""
    import re
    group, artifact = coordinates.split(":")
    text = fetch(f"{repository}{group.replace('.', '/')}/{artifact}/maven-metadata.xml").read_text()
    versions = [v for v in re.findall(r"<version>([^<]+)</version>", text) if wanted(v)]
    key = lambda v: [int(x) if x.isdigit() else -1 for x in re.split(r"[.\-+]", v)]
    return max(versions, key=key) if versions else None


def loader_version(loader, game):
    """The newest version of a loader for a game, or None when there is none."""
    if loader == "fabric":
        return newest(FABRIC, "net.fabricmc:fabric-loader", lambda v: v[0].isdigit())
    if loader == "quilt":
        return newest(QUILT, "org.quiltmc:quilt-loader", lambda v: "-" not in v)
    if loader == "forge":
        return newest(FORGE, "net.minecraftforge:forge", lambda v: v.startswith(game + "-"))
    if loader == "neoforge":
        if game == "1.20.1":
            return newest(NEOFORGE, "net.neoforged:forge", lambda v: v.startswith("1.20.1-"))
        parts = game.split(".")
        if parts[0] == "1":
            start = f"{parts[1]}.{parts[2] if len(parts) > 2 else 0}."
            return newest(NEOFORGE, "net.neoforged:neoforge", lambda v: v.startswith(start) and "alpha" not in v)
        start = f"{game}.0." if len(parts) == 2 else f"{game}."
        return newest(NEOFORGE, "net.neoforged:neoforge", lambda v: v.startswith(start) and "alpha" not in v)
    raise ValueError(loader)


def install(loader, game):
    """Sets up a server once. Returns (folder, java version, command after "java")."""
    version = loader_version(loader, game)
    if version is None:
        return None
    base = WORK / "servers" / f"{loader}-{game}"
    java = java_for(game)
    if loader in ("fabric", "quilt"):
        repo, group, artifact = (FABRIC, "net.fabricmc", "fabric-loader") if loader == "fabric" else (QUILT, "org.quiltmc", "quilt-loader")
        info = json.loads(maven(repo, f"{group}:{artifact}:{version}", extension="json").read_text())
        jars = [maven(repo, f"{group}:{artifact}:{version}")]
        for library in info["libraries"]["common"] + info["libraries"]["server"]:
            jars.append(maven(library.get("url", FABRIC), library["name"]))
        try:
            jars.append(maven(FABRIC, f"net.fabricmc:intermediary:{game}"))
        except urllib.error.HTTPError:
            pass  # nothing is hidden from 26.1 on
        jars += server_class_path(game)
        base.mkdir(parents=True, exist_ok=True)
        main = info["mainClass"]
        main = main["server"] if isinstance(main, dict) else main
        return base, java, version, ["-cp", os.pathsep.join(map(str, jars)), main]
    # Forge and NeoForge bring their own installer.
    marker = base / f"installed-{version}"
    if loader == "neoforge" and game != "1.20.1":
        installer = maven(NEOFORGE, f"net.neoforged:neoforge:{version}", "-installer")
    elif loader == "neoforge":
        installer = maven(NEOFORGE, f"net.neoforged:forge:{version}", "-installer")
    else:
        installer = maven(FORGE, f"net.minecraftforge:forge:{version}", "-installer")
    if not marker.exists():
        shutil.rmtree(base, ignore_errors=True)
        base.mkdir(parents=True)
        if releases().index(game) < releases().index("1.17"):
            # Installers this old look for the game at an address that is gone, but take a file that is already there.
            shutil.copy(download(game, "server"), base / f"minecraft_server.{game}.jar")
        run = subprocess.run([f"{JAVA[max(java, 8)]}/bin/java", "-jar", str(installer), "--installServer", str(base)], cwd=base,
                             stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=600)
        if run.returncode != 0:
            raise RuntimeError(f"{loader} {game} installer failed: " + run.stdout[-600:])
        marker.write_text("")
    arguments = list(base.glob("libraries/net/*/*/*/unix_args.txt"))
    if arguments:
        return base, java, version, ["@" + str(arguments[0].relative_to(base))]
    jar = next(j for j in sorted(base.glob("*.jar")) if "forge" in j.name and "installer" not in j.name)
    return base, java, version, ["-jar", jar.name]


if __name__ == "__main__":
    import sys
    wanted = sys.argv[1:]
    with ThreadPoolExecutor(4) as pool:
        for spec, future in [(s, pool.submit(install, *s.split(":"))) for s in wanted]:
            try:
                result = future.result()
                print(spec, "->", "no such loader" if result is None else f"{result[2]} on Java {result[1]}")
            except Exception as e:
                print(spec, "FAILED", type(e).__name__, str(e)[-300:])
