"""4s freezers (server traces): ticks idle between attacks past the weapon's speed, by role and phase, with what the
previous attack was; and the mage's / mfrz's attack mix a phase."""
import re, sys, collections
SPEED = {20997: 5, 22325: 5, 26374: 5, 21003: 6, 28922: 6, 27610: 2, 12926: 2, 11804: 6}
I = collections.Counter(); A = collections.Counter(); ex = {}; rooms = 0
for log in sys.argv[1:]:
    R = collections.defaultdict(lambda: {"sw": collections.defaultdict(list), "proc": {}})
    for l in open(log, errors="ignore"):
        m = re.match(r"maiden (\S+) t(\d+) (.*)", l)
        if not m: continue
        k, t, rest = m[1], int(m[2]), m[3]; r = R[k]
        if (p := re.match(r"proc (\d)", rest)): r["proc"][int(p[1])] = t
        if (p := re.match(r"(Mage|Freezer) (swung|cast) (\S+)", rest)): r["sw"][p[1]].append((t, p[3]))
        if (p := re.match(r"(Mage|Freezer) threw (\S+)", rest)): r["sw"][p[1] + "T"].append((t, p[2]))
    for k, r in R.items():
        if 3 not in r["proc"]: continue
        rooms += 1
        def ph(t): return "to 70s" if t < r["proc"][1] else "70s" if t < r["proc"].get(2, 1e9) else "50s" if t < r["proc"][3] else "30s"
        for role in ("Mage", "Freezer"):
            th = sorted(r["sw"][role + "T"])
            for (t0, a0), (t1, a1) in zip(th, th[1:]):
                sp = {"Tbow": 5, "TbowAcc": 6, "Barrage": 5, "Rush": 5, "Xbows": 2, "Zcb": 5, "Ralos": 6, "Bp": 2, "Scythe": 5}.get(a0, 5)
                g = t1 - t0 - sp
                A[(role, ph(t0), a0)] += 1
                if g > 0: I[(role, ph(t1), f"{a0} -> {a1}")] += g; ex.setdefault((role, ph(t1), f"{a0} -> {a1}"), f"{log.split('/')[-1]} {k} t{t0}->t{t1}")
print(f"{rooms} rooms. Idle ticks a room (past the weapon's speed):")
for k, v in sorted(I.items(), key=lambda x: -x[1])[:16]: print(f"  {v / rooms:5.2f}  {k[0]:7s} {k[1]:6s} {k[2]}   e.g. {ex[k]}")
print("attacks a room:", ", ".join(f"{r} {p} {a} {v / rooms:.1f}" for (r, p, a), v in sorted(A.items()) if v / rooms >= 0.3))
