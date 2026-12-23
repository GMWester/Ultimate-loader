"""Fetches published mods from Modrinth, for testing. They stay in the work folder."""
import json
import sys
import urllib.parse
import zipfile
from concurrent.futures import ThreadPoolExecutor

import games

API = "https://api.modrinth.com/v2/"


def query(path, **parameters):
    text = urllib.parse.urlencode({k: json.dumps(v) if isinstance(v, (list, dict)) else v for k, v in parameters.items()})
    return json.loads(games.fetch(f"{API}{path}?{text}", "modrinth/" + urllib.parse.quote(f"{path}-{text}", safe="")[:200] + ".json").read_text())


def version_for(project, loader, game):
    """The newest published build of a mod for exactly this loader and game, or None."""
    versions = query(f"project/{project}/version", loaders=[loader], game_versions=[game])
    return versions[0] if versions else None


def file_of(version):
    entry = next((f for f in version["files"] if f["primary"]), version["files"][0])
    return games.fetch(entry["url"], f"mods/{version['id']}/{entry['filename']}", entry["hashes"]["sha1"])


def popular(loader, game, count, server=True):
    """The most downloaded mods for a loader and game, as (slug, version) pairs. Libraries they need come from needs()."""
    facets = [["project_type:mod"], [f"categories:{loader}"], [f"versions:{game}"]]
    if server:
        facets.append(["server_side:required", "server_side:optional"])
    found = []
    for hit in query("search", facets=facets, index="downloads", limit=min(100, count * 2))["hits"]:
        version = version_for(hit["project_id"], loader, game)
        if version:
            found.append((hit["slug"], version))
        if len(found) == count:
            break
    return found


def needs(version, loader, game, seen=None):
    """The files of everything a mod version requires, for a loader and game of choice. Raises LookupError when one is missing there."""
    seen = {} if seen is None else seen
    for dependency in version["dependencies"]:
        project = dependency.get("project_id")
        if dependency["dependency_type"] != "required" or not project or project in seen:
            continue
        found = version_for(project, loader, game)
        if found is None:
            raise LookupError(project)
        seen[project] = file_of(found)
        needs(found, loader, game, seen)
    return seen


def start_classes(file, loader):
    """The classes a loader calls to start a mod on a server. None are needed by mods that only have data or changes to the game."""
    found = set()
    with zipfile.ZipFile(file) as jar:
        names = set(jar.namelist())
        if loader in ("fabric", "quilt"):
            about = "quilt.mod.json" if loader == "quilt" and "quilt.mod.json" in names else "fabric.mod.json"
            info = json.loads(jar.read(about).decode("utf-8", "replace"), strict=False)
            points = info.get("quilt_loader", info).get("entrypoints", {})
            for kind in ("main", "server", "init", "server_init"):
                listed = points.get(kind, [])
                for point in listed if isinstance(listed, list) else [listed]:
                    text = point if isinstance(point, str) else point["value"]
                    found.add(text.split("::")[0].replace("/", "."))
        else:
            for name in names:
                if name.endswith(".class") and any(mark in jar.read(name) for mark in (b"Lnet/minecraftforge/fml/common/Mod;", b"Lnet/neoforged/fml/common/Mod;", b"Lcpw/mods/fml/common/Mod;")):
                    found.add(name[:-6].replace("/", "."))
    return found


if __name__ == "__main__":
    def one(spec):
        loader, game, count = spec.split(":")
        result = popular(loader, game, int(count))
        with ThreadPoolExecutor(6) as inner:
            files = list(inner.map(lambda pair: file_of(pair[1]), result))
        return f"{loader} {game}: {len(files)} mods, {sum(f.stat().st_size for f in files) // 1048576} MB: " + ", ".join(slug for slug, _ in result[:14])

    with ThreadPoolExecutor(3) as pool:
        for line in pool.map(one, sys.argv[1:]):
            print(line)
