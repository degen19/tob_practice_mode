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
# The collapse frame each crumbling pillar is frozen at in Normal (gen.py CRUMBLE_FRAMES)
CRUMBLE = {"crumble_1": 4, "crumble_2": 6, "crumble_3": 7}


def poses_of(specs):
    with tempfile.NamedTemporaryFile(suffix=".json", delete=False) as f:
        path = f.name
    subprocess.run(["java", "-cp", os.environ["CLASSPATH"], "Pose", "pose", path] + specs, check=True, capture_output=True)
    with open(path) as f:
        data = json.load(f)
    os.remove(path)
    return [data[s] for s in specs]


def pose(spec):
    return poses_of([spec])[0]


# The lobby's mode-switch animations, as runs of frames (sequence, first, last; last -1 is its end, and a run that
# counts down plays backwards). "calm" (to Entry) runs from the frozen pose into the idle and holds its first frame;
# "rising" (back to Normal) runs from there to the frozen pose and holds it. "npc" is the boss whose model plays them.
# "loop" would animate the live parts of a frozen pose (from the frame it's frozen at): looping, or holding its last
# frame with "hold". None has one: Bloat's flies buzz with his idle, and Maiden's swirl and Verzik's ring are baked in.
# "rest" is where each boss settles once calm: the held body, still, so nothing replays the calm animation when the
# boss comes back into someone's view (a client restarts an npc's stand animation then). Parts its idle fades go on
# fading.
TRANSITIONS = {
    "maiden": {"npc": 8360, "calm": [(8092, 16, -1), (8090, 0, 0)], "rising": [(8092, 0, 16)], "rest": {"idle": 8090}},
    "bloat": {"npc": 8359, "calm": [(8082, 100, 82), (8080, 0, 0)], "rising": [(8082, 82, 100)], "rest": {"idle": 8080}},
    "nylocas": {"npc": 8355, "calm": [(8075, 6, -1), (8002, 0, 0)], "rising": [(8075, -1, 6)], "rest": {"idle": 8002}},
    "sotetseg": {"npc": 8388, "calm": [(8138, 10, -1), (8137, 0, 0)], "rising": [(8138, 0, 10)], "rest": {"idle": 8137}},
    "xarpus": {"npc": 8340, "calm": [(8061, 24, 0), (8060, 0, 0)], "rising": [(8061, 0, 24)], "rest": {"idle": 8060, "moves": 40}},
    "verzik": {"npc": 8374, "calm": [(8123, 12, -1), (8120, 0, 0)], "rising": [(8123, 0, 12)], "rest": {"idle": 8120}},
}


def sequences_of(ids):
    with tempfile.NamedTemporaryFile(suffix=".json", delete=False) as f:
        path = f.name
    subprocess.run(["java", "-cp", os.environ["CLASSPATH"], "Pose", "seqs", path] + [str(i) for i in ids], check=True, capture_output=True)
    with open(path) as f:
        data = json.load(f)
    os.remove(path)
    return data


def sequences():
    ids = sorted({run[0] for t in TRANSITIONS.values() for k in ("calm", "rising", "loop") for run in t.get(k, [])})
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


def live(held, raw, faces):
    """A pose held still with [faces] left live: gen.py keeps every vertex of [raw] in the model, labelled as it was,
    so an animation still swings those faces round the right pivots (it works them out from all a label's vertices,
    used or not), while the held body carries the label nothing moves."""
    return {"held": held, "raw": raw, "live": sorted(faces)}


def maiden():
    """Her special attack (risen on her blood column) with the swirl of her idle model, red and squashed to her feet."""
    body = pose("npc:8360:8092:16")
    raw = pose("npc:8360:-1:0")
    swirl = {f[5] for f in raw["f"] if f[3] == 0}
    return merge(body, ids(body) - swirl, raw, swirl, colour=BLOOD, scale=(0.85, 0.45), alpha=90)


def bloat():
    """Waking with a stomp (leg kicked up, arm raised), the flies of his idle live and buzzing, moved over to where his
    head is in the stomp."""
    stomp = pose("npc:8359:8082:100")
    first, fading, carried = idle_faces(8359, 8080, 40)
    flies = carried & fading
    near = {i for j in flies for i in stomp["f"][j][:3]}
    body = [i for i in range(len(stomp["v"])) if i not in near]
    top = sorted(body, key=lambda i: stomp["v"][i][1])[: len(body) // 20]
    high = sorted(body, key=lambda i: first["v"][i][1])[: len(body) // 20]
    centre = lambda m, vs: [sum(m["v"][i][k] for i in vs) / len(vs) for k in range(3)]
    shift = [a - b for a, b in zip(centre(stomp, top), centre(first, high))]
    return {**live(stomp, pose("npc:8359:-1:0"), flies), "shift": shift}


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
    for name, frame in (("crumble_1", CRUMBLE["crumble_1"]), ("crumble_2", CRUMBLE["crumble_2"]), ("crumble_3", CRUMBLE["crumble_3"])):
        m = pose(f"loc:32688:8052:{frame}")
        m["f"] = [f for f in m["f"] if f[4] < 250 and area(m, f) >= 4]
        for f in m["f"]:
            f[3] = nearest(f[3], palette)
        out[name] = m
    return out


def pillar_fall():
    """Verzik's collapsing pillar for the mode switch: the collapse's frames, and each of its colours mapped to the
    standing pillar's stone as pillars() recolours the crumble poses (so the animated pillar settles onto them)."""
    standing = pose("loc:32687:-1:0")
    palette = sorted({f[3] for f in standing["f"]})
    collapse = pose("loc:32688:8052:0")
    recolour = {c: nearest(c, palette) for c in sorted({f[3] for f in collapse["f"]})}
    return {"sequence": sequences_of([8052])["8052"], "recolour": {str(k): v for k, v in recolour.items() if k != v}}


def idle_faces(npc, idle, moves=None):
    """The idle's first frame, and the faces it fades and those it carries more than [moves] model units."""
    count = len(sequences_of([idle])[str(idle)]["frames"])
    frames = poses_of([f"npc:{npc}:{idle}:{f}" for f in range(count)])
    first = frames[0]
    moved = [max(math.dist(f["v"][i], first["v"][i]) for f in frames) for i in range(len(first["v"]))]
    faded = [max(f["f"][j][4] for f in frames) - min(f["f"][j][4] for f in frames) for j in range(len(first["f"]))]
    fading = {j for j in range(len(first["f"])) if faded[j] > 20}
    carried = set() if moves is None else {j for j, f in enumerate(first["f"]) if min(moved[f[0]], moved[f[1]], moved[f[2]]) > moves}
    return first, fading, carried


def rest(npc, idle, moves=None):
    """The idle's first frame held still, with the faces the idle fades or carries left live (see [live]): Bloat's
    flies, Sotetseg's glow, Xarpus's dripping acid."""
    first, fading, carried = idle_faces(npc, idle, moves)
    return live(first, pose(f"npc:{npc}:-1:0"), fading | carried)


def main():
    poses = {
        "maiden": maiden(),
        "bloat": bloat(),
        "nylocas": nylocas(),
        "sotetseg": pose("npc:8388:8138:10"),
        "xarpus": pose("npc:8340:8061:24"),
        "verzik": verzik(),
        "board": pose("loc:32655:-1:0"),
        "case": pose("loc:61674:-1:0"),
    }
    poses.update(pillars())
    poses["pillar_fall"] = pillar_fall()
    for name, m in poses.items():
        if name in ("transitions", "rests") or "held" in m:
            continue
        keep = [f for f in m["f"] if f[4] < 250 and area(m, f) >= 1]
        m["f"] = keep
    poses["transitions"] = {"bosses": TRANSITIONS, "sequences": sequences()}
    poses["rests"] = {name: rest(t["npc"], t["rest"]["idle"], t["rest"].get("moves")) for name, t in TRANSITIONS.items() if "rest" in t}
    with gzip.open(OUT, "wt") as f:
        json.dump(poses, f, separators=(",", ":"))
    print({k: len(m["live"]) if "live" in m else len(m["f"]) for k, m in poses.items() if k not in ("transitions", "rests")})


if __name__ == "__main__":
    main()
