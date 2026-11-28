"""Every clean Blert room of a scale as a library the bots can switch between when Bloat leaves one room's path: per
room his south-west tile each tick, the down ticks, and per player its tile each tick, its attacks and its stall casts.

python3 blert_library.py <scale> <out.json>
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from blert_procedure import ATK, BX, BY, TOP, build


def room(scale, uuid):
    ev = json.load(open(os.path.join(TOP, str(scale), uuid + ".json")))
    proc = build(scale, uuid)
    acts = {}
    casts = {}
    for e in ev:
        n = e.get("player", {}).get("name")
        if not n:
            continue
        if e["type"] == 5:
            acts.setdefault(n, {})[str(e["tick"])] = ATK.get(e["attack"]["type"], "UNKNOWN")
        elif e["type"] == 11:
            casts.setdefault(n, []).append(e["tick"])
    return {
        "source": uuid,
        "bloat": proc["bloat_track"],
        "downs": proc["downs"],
        "players": [
            {"name": p["name"], "stall": p["stall"], "track": p["track"], "acts": acts.get(p["name"], {}), "casts": sorted(casts.get(p["name"], []))}
            for p in proc["players"]
        ],
    }


def library(scale):
    clean = json.load(open(os.path.join(TOP, "clean.json")))
    return {"scale": scale, "rooms": [room(scale, uuid) for uuid, _ in sorted(clean[str(scale)], key=lambda r: r[1])]}


if __name__ == "__main__":
    with open(sys.argv[2], "w") as f:
        json.dump(library(int(sys.argv[1])), f, separators=(",", ":"))
