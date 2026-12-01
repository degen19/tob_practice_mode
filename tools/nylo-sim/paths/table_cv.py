"""table_cv.py: how well an empirical step table predicts Blert's floor steps (2-fold by room):
key = (tile, size, pillar) / + previous step / (tile, size, stop tile); mode of the other half, centre rule as fallback."""
import sys, glob, collections, random
exec(open('steps3.py').read().split("files = glob.glob")[0])
files = sorted(glob.glob('/home/claude/blertdata/wide/*/*.json.gz'))
random.seed(1)
recs = []
for i, f in enumerate(files):
    try: s = extract(f)
    except Exception: continue
    fold = i % 2
    for k, p in s['npos'].items():
        parts = k.split(':')
        ts = sorted(p); size = p[ts[0]][2]
        if len(parts) == 4 and parts[0] != 'wNone': off = next((t for t in ts if not in_lane(*p[t][:2])), None)
        elif len(parts) == 5: off = ts[0]
        else: continue
        if off is None: continue
        still = next((a for a, b in zip(ts, ts[1:]) if a >= off and p[a][:2] == p[b][:2]), None)
        if still is None: continue
        sx, sz = p[still][:2]
        near = [q for q in PILLARS if beside(sx, sz, size, q)]
        if not near: continue
        px, pz = PILLARS[near[0]]; prev = (0, 0); STOP = (sx, sz)
        for a, b in zip(ts, ts[1:]):
            if b != a + 1 or a < off or b > still: continue
            A, B = p[a][:2], p[b][:2]
            if A == B: continue
            d = (B[0] - A[0], B[1] - A[1])
            recs.append((fold, len(parts), A, size, near[0], prev, (sx, sz), d, rules(*A, size, px, pz)['centre2_xz']))
            prev = d
print(len(recs), 'steps from', len(files), 'rooms')
keys = {'tile': lambda r: (r[2], r[3], r[4]), 'tile+prev': lambda r: (r[2], r[3], r[4], r[5]), 'tile+stop': lambda r: (r[2], r[3], r[6]),
        'tile+kind': lambda r: (r[2], r[3], r[4], r[1])}
for name, kf in keys.items():
    ok = tot = cov = 0
    for test in (0, 1):
        tab = collections.defaultdict(collections.Counter)
        for r in recs:
            if r[0] != test: tab[kf(r)][r[7]] += 1
        for r in recs:
            if r[0] != test: continue
            tot += 1; c = tab.get(kf(r))
            if c and sum(c.values()) >= 3: cov += 1; pred = c.most_common(1)[0][0]
            else: pred = (r[8][0] - r[2][0], r[8][1] - r[2][1])
            ok += pred == r[7]
    print(f'{name:10s} {ok * 100 / tot:.1f}% (table used {cov * 100 / tot:.0f}%)')
base = sum((r[8][0] - r[2][0], r[8][1] - r[2][1]) == r[7] for r in recs)
print(f'centre rule {base * 100 / len(recs):.1f}%')
