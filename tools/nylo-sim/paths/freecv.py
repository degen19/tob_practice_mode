"""freecv.py N: 2-fold step-table accuracy on Blert steps whose step isn't onto another live nylo's SW tile (t-1),
for keys of growing detail with back-off: (tile,size,stop) / + previous step / + previous two steps."""
import sys, glob, collections
exec(open('/home/claude/work/paths/steps3.py').read().split("files = glob.glob")[0])
files = sorted(glob.glob('/home/claude/blertdata/wide/*/*.json.gz'))
files = files[::max(1, len(files) // int(sys.argv[1]))] if len(sys.argv) > 1 else files
recs = []
for i, f in enumerate(files):
    try: s = extract(f)
    except Exception: continue
    def hp_at(k, t):
        h = None
        for tt, v in s['hp'].get(k, []):
            if tt <= t: h = v
        return 1 if h is None else h
    by_t = collections.defaultdict(dict)
    for k, p in s['npos'].items():
        for t, v in p.items(): by_t[t][k] = v
    for k, p in s['npos'].items():
        parts = k.split(':'); ts = sorted(p); size = p[ts[0]][2]
        if len(parts) == 4 and parts[0] != 'wNone': off = next((t for t in ts if not in_lane(*p[t][:2])), None)
        elif len(parts) == 5: off = ts[0]
        else: continue
        if off is None: continue
        fin = next((ts[j] for j in range(len(ts) - 3) if ts[j] >= off and all(p[ts[j + q]][:2] == p[ts[j]][:2] for q in range(4))), None)
        if fin is None: continue
        S = p[fin][:2]
        if not any(beside(*S, size, q) for q in PILLARS): continue
        prev = [(0, 0), (0, 0)]
        for t in ts:
            if t <= off or t > fin or t - 1 not in p: continue
            A, B = p[t - 1][:2], p[t][:2]
            if A == S: continue
            d = (B[0] - A[0], B[1] - A[1])
            sws = {(v[0], v[1]) for k2, v in by_t[t - 1].items() if k2 != k and hp_at(k2, t - 1) > 0}
            recs.append((i % 2, A, size, S, tuple(prev), d, B in sws))
            prev = [d, prev[0]]
print(len(recs), 'steps;', sum(r[6] for r in recs), 'end on another SW')
keys = [('tile+stop', lambda r: (r[1], r[2], r[3])), ('+prev', lambda r: (r[1], r[2], r[3], r[4][0])), ('+prev2', lambda r: (r[1], r[2], r[3], r[4]))]
tabs = {}
for test in (0, 1):
    for name, kf in keys:
        t = collections.defaultdict(collections.Counter)
        for r in recs:
            if r[0] != test: t[kf(r)][r[5]] += 1
        tabs[(test, name)] = t
for upto in range(1, 4):
    ok = tot = 0
    for r in recs:
        pred = None
        for name, kf in reversed(keys[:upto]):
            c = tabs[(r[0], name)].get(kf(r))
            if c and sum(c.values()) >= 3: pred = c.most_common(1)[0][0]; break
        tot += 1; ok += pred == r[5]
    print(f'keys up to {keys[upto - 1][0]}: {ok * 100 / tot:.1f}%')
