"""How players play Bloat's walks, by role, so Blert and the server bots can be put side by side.

python3 behaviour.py blert <scale> [library.json]
python3 behaviour.py server <scale> <recording.jsonl>...

For every walking tick of a player inside the room, after their first swing:
  seen      - Bloat sees their tile (flies can land on them)
  watched   - a staller sees their tile (flies bounce to them from a staller) - non-stallers only
  lane      - they stand next to the pillar
  moved     - they stepped this tick
  far       - more than one tile off the lane
  front     - on a swing tick, on the side Bloat is heading to
  swing/stall rates per walking tick, and the median gap between swings
Rooms where a player both pnecks and stalls count as stallers; players who never cast are non-stallers.
"""
import glob
import json
import os
import statistics
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from team import RING_SET, ray_clear

BX, BY = 3280, 4432


def blert_rooms(scale, path=None):
    path = path or os.path.join(HERE, "../../content/raids/tob-bloat/src/main/resources/tob/bloat/library_%d.json" % scale)
    for r in json.load(open(path))["rooms"]:
        yield {
            "bloat": {int(k): tuple(v) for k, v in r["bloat"].items()},
            "downs": r["downs"],
            "players": [
                {"track": {int(k): tuple(v) for k, v in p["track"].items()}, "acts": {int(k) for k in p["acts"]}, "casts": set(p["casts"])}
                for p in p_list(r)
            ],
        }


def p_list(r):
    return r["players"]


def server_rooms(paths):
    for f in paths:
        ev = [json.loads(l) for l in open(f)]
        names = sorted({e["player"]["name"] for e in ev if e.get("type") == 4})
        bloat = {}
        downs = [e["tick"] for e in ev if e.get("type") == 110]
        ps = {n: {"track": {}, "acts": set(), "casts": set()} for n in names}
        for e in ev:
            t = e.get("tick")
            if e.get("type") == 4:
                ps[e["player"]["name"]]["track"][t] = (e["xCoord"] - BX, e["yCoord"] - BY)
            elif e.get("type") in (7, 8, 9) and "npc" in e:
                bloat[t] = (e["xCoord"] - BX, e["yCoord"] - BY)
            elif e.get("type") == 5:
                ps[e["player"]["name"]]["acts"].add(t)
            elif e.get("type") == 11:
                ps[e["player"]["name"]]["casts"].add(t)
        yield {"bloat": bloat, "downs": downs, "players": list(ps.values())}


def down_at(room, t):
    return any(d <= t < d + 33 for d in room["downs"])


def measure(rooms):
    stats = {"stall": {}, "free": {}}
    for room in rooms:
        stallers = [p for p in room["players"] if p["casts"]]
        for p in room["players"]:
            role = "stall" if p["casts"] else "free"
            s = stats[role]
            if not p["acts"]:
                continue
            first = min(p["acts"])
            walk = [t for t in sorted(p["track"]) if t >= first and t in room["bloat"] and not down_at(room, t) and t + 1 in room["bloat"]]
            if not walk:
                continue
            for t in walk:
                x, y = p["track"][t]
                if not (8 <= x <= 23 and 8 <= y <= 23):
                    continue
                bx, by = room["bloat"][t]
                nx, ny = room["bloat"][t + 1]
                cx, cy = bx + 2, by + 2
                add(s, "ticks", 1)
                add(s, "seen", ray_clear(cx, cy, x, y))
                if role == "free":
                    add(s, "watched", any(o["track"].get(t) and ray_clear(*o["track"][t], x, y) for o in stallers))
                add(s, "lane", (x, y) in RING_SET)
                far = max(0, 12 - x, x - 19, 12 - y, y - 19) > 1
                add(s, "far", far)
                prev = p["track"].get(t - 1)
                add(s, "moved", prev is not None and prev != (x, y))
                if t in p["acts"]:
                    add(s, "swings", 1)
                    add(s, "front", ((x - cx) * (nx - bx) + (y - cy) * (ny - by)) > 0)
                    add(s, "swing seen", ray_clear(cx, cy, x, y))
                if t in p["casts"]:
                    add(s, "stalls", 1)
            acts = sorted(a for a in p["acts"] if a in walk)
            s.setdefault("gaps", []).extend(b - a for a, b in zip(acts, acts[1:]))
    return stats


def add(s, k, v):
    s[k] = s.get(k, 0) + int(v)


def report(stats):
    out = {}
    for role, s in stats.items():
        n = s.get("ticks", 0)
        if not n:
            continue
        sw = max(1, s.get("swings", 0))
        between = n - s.get("swings", 0)
        out[role] = {
            "player-ticks": n,
            "seen %": round(100 * (s.get("seen", 0) - s.get("swing seen", 0)) / max(1, between)),
            "watched %": round(100 * s.get("watched", 0) / n) if role == "free" else None,
            "lane %": round(100 * s.get("lane", 0) / n),
            "far %": round(100 * s.get("far", 0) / n),
            "moved %": round(100 * s.get("moved", 0) / n),
            "swings /10t": round(10 * s.get("swings", 0) / n, 2),
            "front %": round(100 * s.get("front", 0) / sw),
            "stalls /10t": round(10 * s.get("stalls", 0) / n, 2),
            "swing gap": statistics.median(s["gaps"]) if s.get("gaps") else None,
        }
    return out


if __name__ == "__main__":
    kind, scale = sys.argv[1], int(sys.argv[2])
    rooms = blert_rooms(scale, *(sys.argv[3:4])) if kind == "blert" else server_rooms(sys.argv[3:])
    print(json.dumps(report(measure(rooms)), indent=1))
