"""Obligator in duos: when the freezer uses it, on what, and how many crabs lose HP on the landing tick."""
import json, glob, collections
defs = json.load(open("/home/claude/tob_practice_mode/tools/blert/defs/attack_definitions.json"))
N = {d["protoId"]: d["name"] for d in defs}
SP = {(13, 1): "N1", (17, 1): "N2", (21, 1): "N3", (25, 1): "N4", (25, 3): "N4", (13, 21): "S1", (17, 21): "S2", (21, 21): "S3", (25, 21): "S4", (25, 19): "S4"}
files = sorted(glob.glob("/home/claude/blertdl/recent2/*-*.json"))
idx = json.load(open("/home/claude/blertdl/maiden/2/index.json"))
files += [f"/home/claude/blertdl/maiden/2/{c['uuid']}.json" for c in idx if c["startTime"] >= "2026-11-01"]
hits = collections.Counter(); when = collections.Counter(); dmg = collections.defaultdict(list); bar = collections.defaultdict(list); n = 0
for f in files:
    ev = json.load(open(f)); n += 1
    births = {}; hp = collections.defaultdict(dict)
    for e in ev:
        if e["type"] in (7, 8) and e["npc"]["id"] == 8366:
            r = e["npc"]["roomId"]
            births.setdefault(r, (e["tick"], SP.get((e["xCoord"] - 3160, 4457 - e["yCoord"]), "?")))
            h = e["npc"].get("hitpoints")
            if h is not None: hp[r][e["tick"]] = h >> 16
    st = []
    for t in sorted({t for t, _ in births.values()}):
        if not st or t - st[-1] > 5: st.append(t)
    def drop(r, t):
        a = [v for u, v in hp[r].items() if u <= t - 1]; b = [v for u, v in hp[r].items() if u <= t]
        return (a[-1] if a else None, b[-1] if b else None)
    for e in ev:
        if e["type"] != 5: continue
        a = N.get(e["attack"]["type"], ""); t = e["tick"]
        if "OBLIGATOR" not in a and "BARRAGE" not in a: continue
        w = max([k for k, s in enumerate(st) if s <= t], default=-1)
        land = t + (1 if "OBLIGATOR" in a else 2)
        lost = []
        for r, (bt, nm) in births.items():
            if bt > t: continue
            x, y = drop(r, land)
            if x and y is not None and y < x: lost.append((nm, x - y))
        tgt = births.get((e["attack"].get("target") or {}).get("roomId"), (0, "her"))[1]
        if "OBLIGATOR" in a:
            k = "thrust" if "THRUST" in a else "smash"
            hits[(k, len(lost))] += 1; when[(k, ["pre", "70s", "50s", "30s"][w + 1], f"+{t - st[w]}" if w >= 0 else "", tgt)] += 1
            dmg[k] += [d for _, d in lost]
        else:
            bar["crabs"].append(len(lost)); bar["dmg"] += [d for _, d in lost]
print(f"{n} rooms")
print("Obligator: crabs losing HP on the landing tick:", sorted(hits.items()))
print("when / target:", sorted(when.items(), key=lambda x: -x[1])[:16])
for k, v in dmg.items(): print(k, "avg per crab hit", round(sum(v) / len(v), 1), "n", len(v))
print("barrage: crabs hit avg", round(sum(bar["crabs"]) / len(bar["crabs"]), 2), "avg per crab", round(sum(bar["dmg"]) / max(1, len(bar["dmg"])), 1))
