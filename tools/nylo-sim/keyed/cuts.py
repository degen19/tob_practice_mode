"""cuts.py SIZE LOGGLOB: per wave, our live-count thresholds that put the same share of our rooms in each leave bucket
as Blert's fast rooms (<= 12, 15+ live at the wave's spawn), from the crew's nylowavealive trace. Rows: cut, size,
wave, highest count in bucket 0, lowest count in bucket 2."""
import sys, re, glob, json, collections
size = int(sys.argv[1])
bl = json.load(open(f'/home/claude/work/keyed/blert_alive_q{size}.json'))
ours = collections.defaultdict(list)
for f in glob.glob(sys.argv[2]):
    for m in re.finditer(r'^nylowavealive (\S+) w(\d+) (\d+)$', open(f, errors='ignore').read(), re.M):
        ours[int(m.group(2))].append(int(m.group(3)))
for w in sorted(ours):
    v = sorted(ours[w]); n = len(v)
    if str(w) not in bl or n < 20: continue
    p0, p2 = bl[str(w)]
    F = lambda a: sum(x <= a for x in v) / n
    cands = range(min(v) - 1, max(v) + 2)
    t0 = min(cands, key=lambda a: (abs(F(a) - p0), a))
    t2 = min(cands, key=lambda a: (abs((1 - F(a - 1)) - p2), -a))
    if t2 <= t0: t2 = t0 + 1
    print(f'cut\t{size}\t{w}\t{t0}\t{t2}')
