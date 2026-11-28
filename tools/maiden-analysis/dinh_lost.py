"""The melee's lost ticks around its Dinh's (server traces): between the 70s and 30s procs, every gap between its swings
past its weapon's speed, split into the gap that ends in the Dinh's (walking to it), the two after (getting back on rhythm)
and the rest; and how far it walks to the Dinh's tile."""
import re, sys, collections, statistics
SPEED = {22325: 5, 21015: 5, 13652: 4, 23987: 7, 26374: 5, 20997: 5, 28922: 6, 21003: 6, 11804: 6}
tot = collections.Counter(); walk = []; rooms = 0; per = []
for log in sys.argv[1:]:
    R = collections.defaultdict(lambda: {"sw": [], "proc": {}, "din": None, "pos": {}})
    for l in open(log, errors="ignore"):
        m = re.match(r"maiden (\S+) t(\d+) (.*)", l)
        if not m: continue
        k, t, rest = m[1], int(m[2]), m[3]; r = R[k]
        if (p := re.match(r"proc (\d)", rest)): r["proc"][int(p[1])] = t
        if (p := re.match(r"Melee swung (\d+) at", rest)): r["sw"].append((t, int(p[1])))
        if (p := re.match(r"Melee fires Dinh at \S+ from (\d+),(\d+)", rest)) and r["din"] is None: r["din"] = (t, (int(p[1]), int(p[2])))
        if (p := re.match(r"Melee@(\d+),(\d+) ", rest)): r["pos"][t] = (int(p[1]), int(p[2]))
    for k, r in R.items():
        if 1 not in r["proc"] or 3 not in r["proc"]: continue
        rooms += 1; a, b = r["proc"][1], r["proc"][3]
        sw = [(t, w) for t, w in r["sw"] if a <= t <= b]
        din = next((t for t, w in r["sw"] if w == 21015 and t >= a), None)
        lost = collections.Counter()
        for (t0, w0), (t1, w1) in zip(sw, sw[1:]):
            g = t1 - t0 - SPEED.get(w0, 5)
            if g <= 0: continue
            if din is not None and t1 == din: lost["walking to the Dinh's"] += g
            elif din is not None and t0 >= din and len([x for x, _ in sw if din <= x <= t0]) <= 2: lost["after the Dinh's"] += g
            else: lost["other"] += g
        tot.update(lost); per.append(sum(lost.values()))
        if r["din"] and din:
            prev = [p for t, p in sorted(r["pos"].items()) if t < r["din"][0]]
            if prev: walk.append(max(abs(prev[-1][0] - r["din"][1][0]), abs(prev[-1][1] - r["din"][1][1])))
print(f"{rooms} rooms; melee ticks lost 70s -> 30s a room: {sum(per) / max(1, rooms):.2f} (" + ", ".join(f"{k} {v / max(1, rooms):.2f}" for k, v in tot.most_common()) + ")")
if walk: print(f"tiles from its last swing tile to the Dinh's tile: median {statistics.median(walk)}, " + ", ".join(f"{x}: {c}" for x, c in sorted(collections.Counter(walk).items())))
