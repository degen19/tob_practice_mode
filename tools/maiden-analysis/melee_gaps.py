"""Every melee swing gap past its weapon's speed (server traces), with the swings either side, where it stood and what
it did in between, grouped; and the gaps before the 70s."""
import re, sys, collections
SPEED = {22325: 5, 21015: 5, 13652: 4, 23987: 7, 26374: 5, 20997: 5, 28922: 6, 21003: 6, 11804: 6}
G = collections.Counter(); ex = {}; pre = collections.Counter(); rooms = 0
for log in sys.argv[1:]:
    R = collections.defaultdict(lambda: {"sw": [], "proc": {}, "dec": {}, "mv": collections.defaultdict(list)})
    for l in open(log, errors="ignore"):
        m = re.match(r"maiden (\S+) t(\d+) (.*)", l)
        if not m: continue
        k, t, rest = m[1], int(m[2]), m[3]; r = R[k]
        if (p := re.match(r"proc (\d)", rest)): r["proc"][int(p[1])] = t
        if (p := re.match(r"Melee swung (\d+) at (\S+)", rest)): r["sw"].append((t, int(p[1]), p[2]))
        if (p := re.match(r"Melee@(\d+),(\d+) (\S+)", rest)): r["dec"][t] = (p[3], (int(p[1]), int(p[2])))
        if rest.startswith("Melee ") and not re.match(r"Melee (swung|threw|fires|@|has)", rest): r["mv"][t].append(rest[6:60])
    for k, r in R.items():
        if 1 not in r["proc"]: continue
        rooms += 1; a = r["proc"][1]; end = r["proc"].get(3, 10**9)
        for (t0, w0, g0), (t1, w1, g1) in zip(r["sw"], r["sw"][1:]):
            g = t1 - t0 - SPEED.get(w0, 5)
            if g <= 0 or t1 > end: continue
            ph = "before the 70s" if t1 <= a else "70s-30s"
            d1 = r["dec"].get(t1 - 1) or r["dec"].get(t1) or ("?", None)
            between = sorted({x.split(" (")[0].split(" to ")[0] for u in range(t0 + 1, t1) for x in r["mv"][u]})
            key = f"{ph}: +{g} | {g0.split('@')[0]} -> {d1[0].split(':')[0]}{(':' + d1[0].split(':')[1].split('@')[0]) if ':' in d1[0] else ''} | {', '.join(between)[:70]}"
            G[key] += 1; ex.setdefault(key, f"{log.split('/')[-1]} {k} t{t0}->t{t1}")
print(f"{rooms} rooms")
for k, v in G.most_common(16): print(f"{v:3d}  {k}   e.g. {ex[k]}")
