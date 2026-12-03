"""hold_elite.py SIZE (Blert's fastest rooms in blertdata/elite): nylo_hold.tsv rows - per wave big, the age (ticks since spawning) below which Blert's fastest quarter
almost never kills it: its 20th percentile kill age. Only bigs killed in 80%+ of rooms, and only ages of 6+."""
import sys, json, collections
ARGV = list(sys.argv)
exec(open('/home/claude/work/paths/sweep.py').read().split("files = [] if")[0])
size = int(ARGV[1])
L = json.load(open(f'/home/claude/blertdata/elite/{size}/list.json')); cut = 10 ** 6
ages = collections.defaultdict(list); n = 0
for r in L:
    if r['ticks'] > cut: continue
    s = extract(f"/home/claude/blertdata/elite/{size}/{r['uuid']}.json.gz"); n += 1
    for k, p in s['npos'].items():
        pr = k.split(':')
        if len(pr) != 4 or pr[3] != 'B' or pr[0] == 'wNone': continue
        ts = sorted(p); dead = next((t for t, h in s['hp'].get(k, []) if h <= 0), None)
        if dead is not None and dead - ts[0] < 50: ages[k].append(dead - ts[0])
print(f"# size\tkey\tage: Blert's fastest quarter (<= {cut} ticks, {n} rooms) kills this big at this age or older 80% of the time")
for k in sorted(ages, key=lambda k: int(k.split(':')[0][1:])):
    a = sorted(ages[k])
    if len(a) < 0.8 * n: continue
    q = a[len(a) // 5]
    if q >= 6: print(f"{size}\t{k}\t{q}")
