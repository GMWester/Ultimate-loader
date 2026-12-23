"""Runs published mods, each on its own real server, on a game or loader they were not made for."""
import argparse
import json
import re
import sys
from concurrent.futures import ThreadPoolExecutor, as_completed

import games
import mods
import run


def one(slug, version, source, target, seconds, commands=()):
    """source and target are (loader, game). The mod comes with what it needs, in the versions made for the source."""
    result = {"mod": slug, "from": ":".join(source), "to": ":".join(target)}
    try:
        files = [mods.file_of(version)]
        for project, file in mods.needs(version, *source).items():
            if project != "P7dR8mSH" or target[0] in ("forge", "neoforge"):  # Fabric API is the loader's business
                files.append(file)
    except LookupError as e:
        return {**result, "outcome": "no test", "why": f"needs {e}, which is not published for {source[1]}"}
    began = run.start(*target, files, seconds, commands=commands)
    entries = (began["report"] or {}).get("mods", [])
    own = next((m for m in entries if m["file"] == files[0].name), None)
    status = own["status"] if own else "?"
    if not began["ok"]:
        outcome = "crash"
    elif status == "skipped":
        outcome = "left out"
    else:
        outcome = {"native": "native", "translated": "runs", "partial": "runs, parts missing"}.get(status, status)
        # The loader keeps the game going when a mod's own start code fails. That is not a mod that works.
        failed = re.findall(r"\[Ultimate Loader\] (.* could not be started \(.*\)|.* failed in .*(?:onInitialize\w*|<init>|<clinit>))", began["log"])
        wanted = mods.start_classes(files[0], source[0])
        if failed:
            outcome, began["why"] = "does not start", "; ".join(failed)
        elif status != "skipped" and wanted and not wanted & began["started"]:
            outcome, began["why"] = "never started", "nothing called " + ", ".join(sorted(wanted))
    share = re.search(r"About (\d+)%", "; ".join(own["notes"] if own else []))
    return {**result, "outcome": outcome, "share": int(share.group(1)) if share else 100 if own and status != "skipped" else 0, "why": began["why"] or "; ".join(own["notes"] if own else []), "folder": began.get("folder"),
            "version": version["version_number"], "seconds": began.get("seconds")}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", help="loader:version the mods were made for")
    parser.add_argument("target", help="loader:version to run them on")
    parser.add_argument("--mods", help="names, separated by commas. Default: the most popular ones")
    parser.add_argument("--count", type=int, default=10)
    parser.add_argument("--skip", type=int, default=0)
    parser.add_argument("--seconds", type=int, default=80)
    parser.add_argument("--jobs", type=int, default=4)
    parser.add_argument("--save", help="add the results to this file")
    parser.add_argument("--accept-eula", action="store_true", required=True)
    o = parser.parse_args()
    (games.WORK / "runs").mkdir(parents=True, exist_ok=True)
    source, target = tuple(o.source.split(":")), tuple(o.target.split(":"))
    if o.mods:
        chosen = [(slug, mods.version_for(slug, *source)) for slug in o.mods.split(",")]
    else:
        chosen = [p for p in mods.popular(*source, o.count + o.skip + 5) if p[0] not in ("fabric-api", "forgified-fabric-api")][o.skip:o.skip + o.count]
    games.install(*target)
    with ThreadPoolExecutor(o.jobs) as pool:
        running = [pool.submit(one, *pair, source, target, o.seconds) for pair in chosen if pair[1]]
        for done in as_completed(running):
            r = done.result()
            print(f"{r['outcome']:<20}{r['mod']:<26}{r.get('share', 0):>4}%  {(r['why'] or '')[:230]}", flush=True)
            if o.save:
                with open(o.save, "a") as f:
                    f.write(json.dumps(r) + "\n")
