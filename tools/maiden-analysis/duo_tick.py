"""Duo freezer vs partner rhythm in Blert's fastest duos: each freezer attack's gap to its next, the weapon, and its offset from the partner's swing rhythm."""
import json, glob, collections, sys
defs = json.load(open("/home/claude/tob_practice_mode/tools/blert/defs/attack_definitions.json"))
N = {d["protoId"]: d["name"] for d in defs}
CD = {d["protoId"]: d.get("cooldown") for d in defs}
def sh(a):
    n = N.get(a, str(a))
    return "B" if "BARRAGE" in n else "rush" if "RUSH" in n else {"SCYTHE": "scy", "TWISTED_BOW": "tb", "OBLIGATOR_THRUST": "oblT", "OBLIGATOR_SMASH": "oblS", "ZCB_SPEC": "zcbS", "CLAW_SPEC": "claw", "CHALLY_SPEC": "hal", "ELDER_MAUL_SPEC": "maul", "TONALZTICS_SPEC": "ralos", "BLOWPIPE": "bp", "SANG": "sang"}.get(n, n.lower()[:10])
gaps = collections.Counter(); fixes = collections.Counter(); offs = collections.Counter(); per = []
for f in sorted(glob.glob("/home/claude/blertdl/maiden/2/*-*.json")):
    ev = json.load(open(f)); atk = [e for e in ev if e["type"] == 5]
    b = sorted({e["tick"] for e in ev if e["type"] in (7, 8) and e["npc"]["id"] == 8366})
    if not b: continue
    pl = collections.Counter(e["player"]["name"] for e in atk if sh(e["attack"]["type"]) == "B")
    if not pl: continue
    fz = pl.most_common(1)[0][0]; other = [n for n in {e["player"]["name"] for e in atk} if n != fz]
    if not other: continue
    mine = [(e["tick"], sh(e["attack"]["type"])) for e in atk if e["player"]["name"] == fz]
    theirs = sorted(e["tick"] for e in atk if e["player"]["name"] == other[0])
    def off(t):
        prev = [u for u in theirs if u <= t]
        return (t - prev[-1]) % 5 if prev else None
    line = []
    for (t, a), (t2, a2) in zip(mine, mine[1:]):
        if t < b[0] - 5: continue
        g = t2 - t; gaps[(a, g)] += 1
        o1, o2 = off(t), off(t2)
        if o1 != o2: fixes[(a, g, a2, f"{o1}->{o2}")] += 1
        line.append(f"{t - b[0]:+d}{a}({o1})")
    offs.update(off(t) for t, a in mine if t >= b[0] and a not in ("B", "rush"))
    per.append((f[-41:-33], " ".join(line[:22])))
print("gap after each freezer attack (weapon, ticks to next): ", ", ".join(f"{a} {g}t x{c}" for (a, g), c in sorted(gaps.items(), key=lambda x: -x[1])[:16]))
print("\nnon-freeze attacks by offset from partner's swing (0 = same tick):", sorted(offs.items(), key=lambda x: (x[0] is None, x[0])))
print("\noffset changes (attack, gap, next attack, offset before->after):")
for k, v in fixes.most_common(18): print(f"  {v:3d} {k}")
if "-v" in sys.argv:
    for r in per[:12]: print(*r)
