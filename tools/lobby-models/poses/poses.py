"""Freezes the lobby's bosses and crumbling pillars (and copies the notice board and display case) at the frames picked for them, into tools/lobby-models/poses.json.gz.

Run from the repo root with the server's runtime classpath in CLASSPATH (it reads .data/cache/LIVE):
    javac -d build/pose -cp "$CLASSPATH" tools/lobby-models/poses/Pose.java
    CLASSPATH="$CLASSPATH:build/pose" python3 tools/lobby-models/poses/poses.py
gen.py turns the result into the boss and pillar models. Faces are [a, b, c, colour, alpha, index, priority, render type].
"""
import gzip
import json
import math
import os
import subprocess
import tempfile

OUT = "tools/lobby-models/poses.json.gz"
BLOOD = (0 << 10) | (7 << 7) | 22
WEB = 115


def pose(spec):
    with tempfile.NamedTemporaryFile(suffix=".json", delete=False) as f:
        path = f.name
    subprocess.run(["java", "-cp", os.environ["CLASSPATH"], "Pose", "pose", path, spec], check=True, capture_output=True)
    with open(path) as f:
        data = json.load(f)
    os.remove(path)
    return next(iter(data.values()))


# The attack each boss is frozen in, the frame it's frozen at, and its idle: gen.py builds the lobby's mode-switch
# animations from these (on to Entry: the attack plays out into the idle; back to Normal: up from the idle to the frame).
# "npc" is the boss whose model plays them.
TRANSITIONS = {
    "maiden": {"npc": 8360, "attack": 8092, "frame": 16, "idle": 8090, "rise_from": 0},
    "bloat": {"npc": 8359, "attack": 8082, "frame": 100, "idle": 8080, "rise_from": 82},
    "nylocas": {"npc": 8355, "attack": 8075, "frame": 6, "idle": 8002, "reverse": True},
    "sotetseg": {"npc": 8388, "attack": 8138, "frame": 10, "idle": 8137, "rise_from": 0},
    "xarpus": {"npc": 8340, "idle": 8058},
    "verzik": {"npc": 8374, "attack": 8123, "frame": 12, "idle": 8120, "rise_from": 0},
}


def sequences():
    ids = sorted({v for t in TRANSITIONS.values() for k, v in t.items() if k in ("attack", "idle")})
    ids = [str(i) for i in ids] + [f"npc:{t['npc']}" for t in TRANSITIONS.values()]
    with tempfile.NamedTemporaryFile(suffix=".json", delete=False) as f:
        path = f.name
    subprocess.run(["java", "-cp", os.environ["CLASSPATH"], "Pose", "seqs", path] + ids, check=True, capture_output=True)
    with open(path) as f:
        data = json.load(f)
    os.remove(path)
    return data


def area(m, f):
    a, b, c = m["v"][f[0]], m["v"][f[1]], m["v"][f[2]]
    u = [b[i] - a[i] for i in range(3)]
    v = [c[i] - a[i] for i in range(3)]
    x, y, z = u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]
    return math.sqrt(x * x + y * y + z * z) / 2


def hidden(m):
    """Faces an animation tucks away by crushing them to a point (effects that only show on some frames)."""
    return {f[5] for f in m["f"] if area(m, f) < 4}


def merge(base, keep, extra, take, colour=None, scale=(1, 1), alpha=None):
    v = [list(p) for p in base["v"]]
    f = [list(x) for x in base["f"] if x[5] in keep]
    off = len(v)
    v += [[p[0] * scale[0], p[1] * scale[1], p[2] * scale[0]] for p in extra["v"]]
    for x in extra["f"]:
        if x[5] in take:
            y = list(x)
            y[0] += off
            y[1] += off
            y[2] += off
            if colour is not None:
                y[3] = colour
            if alpha is not None:
                y[4] = alpha
            f.append(y)
    return {"v": v, "f": f}


def ids(m):
    return {f[5] for f in m["f"]}


def maiden():
    """Her special attack (risen on her blood column) with the swirl of her idle model, red and squashed to her feet."""
    body = pose("npc:8360:8092:16")
    raw = pose("npc:8360:-1:0")
    swirl = {f[5] for f in raw["f"] if f[3] == 0}
    return merge(body, ids(body) - swirl, raw, swirl, colour=BLOOD, scale=(0.85, 0.45), alpha=90)


def bloat():
    """Waking with a stomp (leg kicked up, arm raised), with the flies that burst round him a few frames later."""
    stomp = pose("npc:8359:8082:100")
    later = pose("npc:8359:8082:110")
    flies = hidden(stomp) - hidden(later)
    return merge(stomp, ids(stomp) - flies, later, flies)


def nylocas():
    """Lowering in on its thread at the start of the room, the thread white so it shows in the dark."""
    m = pose("npc:8355:8075:6")
    top = max(-p[1] for p in m["v"])
    for f in m["f"]:
        if f[3] == 0 and min(-m["v"][i][1] for i in f[:3]) > top * 0.55:
            f[3] = WEB
    return m


def verzik():
    """Her last form at the top of her melee slam, legs raised, with the blue ring the slam throws out a little later."""
    up = pose("npc:8374:8123:12")
    slam = pose("npc:8374:8123:15")
    idle = pose("npc:8374:8120:0")
    ring = hidden(idle) - hidden(slam)
    return merge(up, ids(up) - ring, slam, ring)


def nearest(colour, palette):
    def hsl(c):
        return (c >> 10) & 63, (c >> 7) & 7, c & 127

    h, s, l = hsl(colour)
    return min(palette, key=lambda p: (min(abs(hsl(p)[0] - h), 64 - abs(hsl(p)[0] - h)) * 2) ** 2 + (hsl(p)[1] - s) ** 2 * 4 + (hsl(p)[2] - l) ** 2)


def pillars():
    """Verzik's pillar early in its collapse, recoloured to the standing pillar's stone so the two kinds match."""
    standing = pose("loc:32687:-1:0")
    palette = sorted({f[3] for f in standing["f"]})
    out = {}
    for name, frame in (("crumble_1", 2), ("crumble_2", 4), ("crumble_3", 5)):
        m = pose(f"loc:32688:8052:{frame}")
        m["f"] = [f for f in m["f"] if f[4] < 250 and area(m, f) >= 4]
        for f in m["f"]:
            f[3] = nearest(f[3], palette)
        out[name] = m
    return out


def main():
    poses = {
        "maiden": maiden(),
        "bloat": bloat(),
        "nylocas": nylocas(),
        "sotetseg": pose("npc:8388:8138:10"),
        "xarpus": pose("npc:8340:8058:0"),
        "verzik": verzik(),
        "board": pose("loc:32655:-1:0"),
        "case": pose("loc:61674:-1:0"),
    }
    poses.update(pillars())
    for name, m in poses.items():
        if name == "transitions":
            continue
        keep = [f for f in m["f"] if f[4] < 250 and area(m, f) >= 1]
        m["f"] = keep
    poses["transitions"] = {"bosses": TRANSITIONS, "sequences": sequences()}
    with gzip.open(OUT, "wt") as f:
        json.dump(poses, f, separators=(",", ":"))
    print({k: (len(m["v"]), len(m["f"])) for k, m in poses.items() if k != "transitions"})


if __name__ == "__main__":
    main()
