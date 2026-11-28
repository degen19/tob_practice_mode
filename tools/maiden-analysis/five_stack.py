"""Blert 5s: the 70s 2s / 3s from their Eye of ayak blitz to the 50s spawn - when frozen, when they move again, and how
far the old crab is from the new one of the same spawn in the ticks after the 50s spawn."""
import json, glob, collections, statistics
defs = json.load(open("/home/claude/tob_practice_mode/tools/blert/defs/attack_definitions.json"))
N = {d["protoId"]: d["name"] for d in defs}
SP = {(13, 1): "N1", (17, 1): "N2", (21, 1): "N3", (13, 21): "S1", (17, 21): "S2", (21, 21): "S3"}
R = collections.defaultdict(list)
for f in sorted(glob.glob("/home/claude/blertdl/maiden/5/*-*.json")):
    ev = json.load(open(f)); born = {}; pos = collections.defaultdict(dict)
    for e in ev:
        if e["type"] in (7, 8) and e["npc"]["id"] == 8366:
            r = e["npc"]["roomId"]; xy = (e["xCoord"] - 3160, 4457 - e["yCoord"])
            born.setdefault(r, (e["tick"], SP.get(xy))); pos[r][e["tick"]] = xy
    st = []
    for t in sorted({t for t, _ in born.values()}):
        if not st or t - st[-1] > 5: st.append(t)
    if len(st) < 2: continue
    s70, s50 = st[0], st[1]; R["50s spawn after 70s"].append(s50 - s70)
    for e in ev:
        if e["type"] != 5: continue
        a = N.get(e["attack"]["type"], ""); r = (e["attack"].get("target") or {}).get("roomId")
        if "ICE_RUSH" not in a or r not in born or born[r][0] != s70 or born[r][1] not in ("N2", "S2", "N3", "S3"): continue
        nm = born[r][1]; ticks = sorted(pos[r]); cast = e["tick"]
        R[f"blitz cast (from 70s spawn)"].append(cast - s70)
        moved = next((t for t in ticks if t > cast + 2 and pos[r][t] != pos[r][max(u for u in ticks if u < t)]), None)
        if moved: R["old crab moves again (from 50s spawn)"].append(moved - s50); R["frozen for (from cast)"].append(moved - cast - 1)
        new = next((q for q, (bt, n2) in born.items() if bt == s50 and n2 == nm), None)
        if new:
            for d in range(0, 7):
                a1, b1 = pos[r].get(s50 + d), pos[new].get(s50 + d)
                if a1 and b1: R[f"old-new distance at 50s +{d}"].append(max(abs(a1[0] - b1[0]), abs(a1[1] - b1[1])))
            R["old crab tile at 50s spawn = its spawn tile"].append(int(pos[r].get(s50) == pos[new].get(s50)))
for k, v in R.items():
    c = collections.Counter(v)
    print(f"{k}: median {statistics.median(v)}  " + ", ".join(f"{x}: {n}" for x, n in sorted(c.items())))
