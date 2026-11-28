"""4s freezers (server traces): every tick a freezer holds (a 'wait' decision, a stand) instead of attacking, by role and
the phase it's in, with the reason the trace gives."""
import re, sys, collections
H = collections.Counter(); ex = {}; rooms = set()
for log in sys.argv[1:]:
    ph = {}
    for l in open(log, errors="ignore"):
        m = re.match(r"maiden (\S+) t(\d+) (.*)", l)
        if not m: continue
        k, t, rest = m[1], int(m[2]), m[3]; rooms.add((log, k))
        if (p := re.match(r"proc (\d)", rest)): ph[k] = int(p[1])
        w = {None: "to 70s", 1: "70s", 2: "50s", 3: "30s"}.get(ph.get(k))
        if (p := re.match(r"(Mage|Freezer)@\S+ (wait|stand\S*)", rest)): key = f"{w}: {p[1]} {p[2]}"
        elif (p := re.match(r"(Mage|Freezer) (stands.*?|holds.*?|waits.*?)( at | for |\(|$)", rest)): key = f"{w}: {p[1]} {p[2][:50]}"
        else: continue
        H[key] += 1; ex.setdefault(key, f"{log.split('/')[-1]} {k} t{t}")
n = len(rooms)
for k, v in sorted(H.items(), key=lambda x: (x[0].split(':')[0], -x[1])): print(f"{v / n:6.2f}/room  {k}   e.g. {ex[k]}")
