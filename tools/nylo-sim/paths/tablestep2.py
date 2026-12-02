"""blockrule.py [N]: candidate blocking rules against Blert's steps near pillars (and everywhere off the lanes).
Primary step = shipped step table, else diagonal/x/z toward the stop tile. A step is blocked when it lands on another
live nylo per the rule; a blocked nylo tries the remaining options (diagonal, x, z toward the stop) that aren't blocked."""
import sys, glob, collections
exec(open('/home/claude/work/paths/steps3.py').read().split("files = glob.glob")[0])
files = sorted(glob.glob('/home/claude/blertdata/wide/*/*.json.gz'))
if len(sys.argv) > 1: files = files[1::max(1, len(files) // int(sys.argv[1]))]
T = {}
for l in open('/home/claude/tob_practice_mode/content/raids/tob-bloat/src/main/resources/tob/nylo_steps.tsv'):
    if l.startswith('#'): continue
    a = list(map(int, l.split('\t'))); T[((a[0], a[1]), a[2], (a[3], a[4]))] = (a[5], a[6])
def tiles(x, z, size): return {(x + a, z + b) for a in range(size) for b in range(size)}
def opts(A, S):
    dx, dz = sign(S[0] - A[0]), sign(S[1] - A[1])
    return [o for o in ((A[0] + dx, A[1] + dz), (A[0] + dx, A[1]), (A[0], A[1] + dz)) if o != A]
RULES = {
    'none': lambda o, size, occ: False,
    'holder SW': lambda o, size, occ: any(sw in tiles(*o, size) for sw, hs in occ),
    'mover SW on holder SW': lambda o, size, occ: any(sw == o for sw, hs in occ),
    'mover SW on any holder tile': lambda o, size, occ: any(o in tiles(*sw, hs) for sw, hs in occ),
    'any overlap': lambda o, size, occ: any(tiles(*o, size) & tiles(*sw, hs) for sw, hs in occ),
}
c = collections.Counter(); n = collections.Counter(); take = collections.Counter()
for f in files:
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
        parts = k.split(':')
        ts = sorted(p); size = p[ts[0]][2]
        if len(parts) == 4 and parts[0] != 'wNone': off = next((t for t in ts if not in_lane(*p[t][:2])), None)
        elif len(parts) == 5: off = ts[0]
        else: continue
        if off is None: continue
        still = next((a for a, b in zip(ts, ts[1:]) if a >= off and p[a][:2] == p[b][:2]), None)
        if still is None: continue
        # the tile it finally settles on (4 ticks still)
        fin = next((ts[i] for i in range(len(ts) - 3) if ts[i] >= off and all(p[ts[i + j]][:2] == p[ts[i]][:2] for j in range(4))), None)
        if fin is None: continue
        S = p[fin][:2]
        if not any(beside(*S, size, q) for q in PILLARS): continue
        for t in ts:
            if t <= off or t > fin or t - 1 not in p or hp_at(k, t) <= 0: continue
            A, B = p[t - 1][:2], p[t][:2]
            if A == S: continue
            occ = [((v[0], v[1]), v[2]) for k2, v in by_t[t - 1].items() if k2 != k and hp_at(k2, t - 1) > 0]
            first = T.get((A, size, S)) or next((o for o in opts(A, S) if free(*o, size)), A)
            order = [first] + [o for o in opts(A, S) if o != first and free(*o, size)]
            stay = [((v[0], v[1]), v[2]) for k2, v in by_t[t - 1].items() if k2 != k and hp_at(k2, t) > 0 and by_t[t].get(k2, (None,))[:2] == v[:2]]
            swh = [hs for sw, hs in stay if sw in tiles(*first, size)]
            oth = [hs for sw, hs in stay if tiles(*first, size) & tiles(*sw, hs)]
            kind = (f'onto a size-{swh[0]} SW' if swh else f'onto a size-{oth[0]} other tile' if oth else 'free')
            if swh or oth:
                myfirst = first in {sw for sw, hs in stay}
                kind += ' (my SW lands on its SW)' if myfirst else ''
            what = 'took it' if B == first else ('back' if t - 2 in p and B == p[t - 2][:2] else 'other')
            c[(size, kind, what)] += 1
    continue
for kk in sorted(set((a, b) for a, b, _ in c)):
    tot = sum(c[(kk[0], kk[1], w)] for w in ('took it', 'other', 'back'))
    print(kk, tot, ' '.join(f"{w}:{c[(kk[0], kk[1], w)] * 100 / tot:.1f}%" for w in ('took it', 'other', 'back')))
