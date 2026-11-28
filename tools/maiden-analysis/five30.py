"""Blert 5s, the 30s wave: where the 3s and 4s are around the clump barrage, and when the 3s stop moving (frozen)."""
import json, glob, collections, statistics
SP = {(21, 1): "N3", (25, 1): "N4", (25, 3): "N4", (21, 21): "S3", (25, 21): "S4", (25, 19): "S4"}
D = collections.defaultdict(list)
for f in sorted(glob.glob("/home/claude/blertdl/maiden/5/*-*.json")):
    ev = json.load(open(f)); first = {}; pos = collections.defaultdict(dict); born = {}
    for e in ev:
        if e["type"] in (7, 8) and e["npc"]["id"] == 8366:
            r = e["npc"]["roomId"]; xy = (e["xCoord"] - 3160, 4457 - e["yCoord"]); t = e["tick"]
            if r not in pos or t - max(pos[r]) > 1: born[(r, t)] = SP.get(xy)   # a reused room id: a new crab
            pos[r][t] = xy
    st = []
    for (r, t) in sorted(born, key=lambda k: k[1]):
        if not st or t - st[-1] > 5: st.append(t)
    if len(st) < 3: continue
    s30 = st[2]
    crabs = [(r, n) for (r, t), n in born.items() if t == s30 and n]
    for r, n in crabs:
        p = pos[r]; ticks = sorted(u for u in p if u >= s30)
        stop = next((u for u in ticks if u > s30 + 1 and p.get(u) == p.get(u - 1)), None)
        if stop: D[f"{n} stops moving (from 30s spawn)"].append(stop - 1 - s30)
        if p.get(s30 + 12): D[f"{n} x at +12"].append(p[s30 + 12][0])
for k in sorted(D):
    v = D[k]; print(f"{k}: median {statistics.median(v)}  " + ", ".join(f"{x}: {c}" for x, c in sorted(collections.Counter(v).items())[:8]))
