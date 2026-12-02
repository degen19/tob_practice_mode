"""The melee's lost ticks from the 70s to the 30s proc (server traces), each with its cause: every gap between two
swings past the first swing's speed (by the move it was ordered as - an Obligator smash is 3, a claw hit 4), with what
the melee did in between. `-v` prints every gap."""
import re, sys, collections

SPEED = {"Smash": 3, "ClawsHit": 4, "Claws": 4, "Maul": 6, "Ralos": 6, "Blowpipe": 2, "BlowpipeAcc": 3, "Crossbows": 2, "Chins": 3, "ChinsAcc": 4, "TbowAcc": 6}
verbose = "-v" in sys.argv
logs = [a for a in sys.argv[1:] if a != "-v"]
causes = collections.Counter(); ex = {}; rooms = 0; per = []
for log in logs:
    R = collections.defaultdict(lambda: {"sw": [], "proc": {}, "move": None, "mv": collections.defaultdict(list)})
    for l in open(log, errors="ignore"):
        m = re.match(r"maiden (\S+) t(\d+) (.*)", l)
        if not m: continue
        k, t, rest = m[1], int(m[2]), m[3]; r = R[k]
        if (p := re.match(r"proc (\d)", rest)): r["proc"][int(p[1])] = t
        if (p := re.match(r"Melee fires (\w+)", rest)): r["move"] = p[1]
        if (p := re.match(r"Melee swung (\d+) at (\S+)", rest)): r["sw"].append((t, r["move"] or "Scythe", p[2]))
        if rest.startswith("Melee ") and not re.match(r"Melee (swung|threw|fires|@|has)", rest): r["mv"][t].append(rest[6:70])
    for k, r in R.items():
        if 1 not in r["proc"] or 3 not in r["proc"]: continue
        rooms += 1; a, b = r["proc"][1], r["proc"][3]; lost = 0
        sw = [s for s in r["sw"] if a <= s[0] <= b]
        for (t0, m0, g0), (t1, m1, g1) in zip(sw, sw[1:]):
            g = t1 - t0 - SPEED.get(m0, 5)
            if g <= 0: continue
            lost += g
            did = sorted({x.split(" (")[0].split(" to ")[0].split(" for ")[0] for u in range(t0 + 1, t1 + 1) for x in r["mv"][u]})
            key = f"{m0} on {g0.split('@')[0]} -> {m1} on {g1.split('@')[0]} | {', '.join(did)[:90]}"
            causes[key] += g; ex.setdefault(key, f"{log.split('/')[-1]} {k} t{t0}->t{t1}")
            if verbose: print(f"{log.split('/')[-1]} {k} t{t0}->t{t1} +{g} {key}")
        per.append(lost)
print(f"{rooms} rooms; melee ticks lost 70s -> 30s a room: {sum(per) / max(1, rooms):.2f}, rooms with none: {sum(1 for x in per if x == 0)}")
for k, v in causes.most_common(20): print(f"{v:4d}  {k}   e.g. {ex[k]}")
