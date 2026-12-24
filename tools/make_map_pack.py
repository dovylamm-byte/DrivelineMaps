#!/usr/bin/env python3
"""
Builds the USB map pack for the regions in branding/branding.json.

    python3 tools/make_map_pack.py <comaps checkout> <output folder>

Run it BEFORE rebrand.py (it reads CoMaps' original server list from private.h).
It downloads each map file once, checks its size and SHA-1 against the app's own
countries.txt, and lays them out the way the app's USB import expects:

    <output>/DrivelineMaps/<version>/World.mwm
    <output>/DrivelineMaps/<version>/US_New York_North.mwm
    ...

Copy the DrivelineMaps folder to the root of a USB stick.
"""
import base64
import hashlib
import json
import re
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent


def find(node, wanted):
    if node["id"] == wanted:
        return node
    for kid in node.get("g", []):
        hit = find(kid, wanted)
        if hit:
            return hit
    return None


def leaves(node):
    if not node.get("g"):
        return [node]
    return [leaf for kid in node["g"] for leaf in leaves(kid)]


def main():
    src, out = Path(sys.argv[1]), Path(sys.argv[2])
    cfg = json.loads((HERE / "branding" / "branding.json").read_text())
    countries = json.loads((src / "data" / "countries.txt").read_text())
    version, series = str(countries["v"]), countries["map_series"]
    servers = json.loads(re.search(r'#define DEFAULT_URLS_JSON R"\((\[.*?\])\)"', (src / "private.h").read_text()).group(1))

    if any("maps.invalid" in u for u in servers):
        sys.exit("This checkout is already rebranded; run make_map_pack.py before rebrand.py.")
    files = [find(countries, "World"), find(countries, "WorldCoasts")]
    for region in cfg["regions"]:
        node = find(countries, region)
        if not node:
            sys.exit(f"Region '{region}' isn't in countries.txt. Use the names CoMaps uses, e.g. 'New York', 'US_Connecticut'.")
        files += leaves(node)

    dest = out / "DrivelineMaps" / version
    dest.mkdir(parents=True, exist_ok=True)
    total = sum(f["s"] for f in files)
    print(f"Map series {series}, version {version}: {len(files)} files, {total / 1e6:.0f} MB")

    for f in files:
        name = f["id"] + ".mwm"
        target = dest / name
        want_sha = base64.b64decode(f["sha1_base64"]).hex()
        if target.exists() and target.stat().st_size == f["s"]:
            print("  have", name)
            continue
        for attempt in range(len(servers) * 2):
            base = servers[attempt % len(servers)]
            url = base.rstrip("/") + "/maps/" + series + "/" + version + "/" + urllib.parse.quote(name)
            try:
                tmp = target.with_suffix(".part")
                h = hashlib.sha1()
                with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "DrivelineMaps-pack/1"}), timeout=60) as r, open(tmp, "wb") as w:
                    while True:
                        chunk = r.read(1 << 20)
                        if not chunk:
                            break
                        h.update(chunk)
                        w.write(chunk)
                if tmp.stat().st_size != f["s"] or h.hexdigest() != want_sha:
                    raise IOError("size/checksum mismatch")
                tmp.rename(target)
                print(f"  got  {name} ({f['s'] / 1e6:.0f} MB) from {base}")
                break
            except Exception as e:
                print(f"  retry {name} from another server ({e})")
                time.sleep(3)
        else:
            sys.exit(f"Could not download {name}")

    (out / "DrivelineMaps" / "README.txt").write_text(
        "Driveline Maps by " + cfg["company"] + "\n\n"
        "Copy this whole DrivelineMaps folder to the top level of a USB stick or SD card.\n"
        "In the app: menu > Import maps from USB, choose the stick, wait, then tap Open map.\n"
        f"Map data version {version} ({series}). Map data (c) OpenStreetMap contributors, ODbL.\n")
    print("Done:", dest)


if __name__ == "__main__":
    main()
