"""steps3.py: Blert floor steps vs step rules that aim at the pillar's footprint (dx = 0 while the nylo's own footprint
overlaps the pillar's columns, likewise dz) instead of its centre tile; straight fallbacks x-first or z-first."""
import sys, glob, collections, os
exec(open('sweep.py').read().split("files = [] if")[0])
def d_rect(f, size, p, n=3):
    if f + size - 1 < p: return 1
    if f > p + n - 1: return -1
    return 0
def rules(fx, fz, size, px, pz):
    cx = (sign(px + 1 - fx), sign(pz + 1 - fz))
    # centre of the nylo against centre of the pillar (big nylo's centre is x+0.5)
    cc = (sign((px + 1) * 2 - (2 * fx + size - 1)), sign((pz + 1) * 2 - (2 * fz + size - 1)))
    rc = (d_rect(fx, size, px), d_rect(fz, size, pz))
    st = (sign(STOP[0] - fx), sign(STOP[1] - fz))
    out = {}
    for name, (dx, dz) in (('centre', cx), ('centre2', cc), ('rect', rc), ('stop', st)):
        for order in ('xz', 'zx'):
            opts = [(fx + dx, fz + dz)] + ([(fx + dx, fz), (fx, fz + dz)] if order == 'xz' else [(fx, fz + dz), (fx + dx, fz)])
            out[name + '_' + order] = next((o for o in opts if o != (fx, fz) and free(*o, size)), (fx, fz))
            def ok(o):
                if o == (fx, fz) or not free(*o, size): return False
                return o[0] == fx or o[1] == fz or (free(o[0], fz, size) and free(fx, o[1], size))
            out[name + '_' + order + '_corner'] = next((o for o in opts if ok(o)), (fx, fz))
    return out
files = glob.glob('/home/claude/blertdata/wide/*/*.json.gz')
if len(sys.argv) > 1: files = files[:int(sys.argv[1])]
c = collections.Counter(); n = 0; miss = collections.Counter()
for f in files:
    try: s = extract(f)
    except Exception: continue
    for k, p in s['npos'].items():
        parts = k.split(':')
        ts = sorted(p); size = p[ts[0]][2]
        if len(parts) == 4 and parts[0] != 'wNone':
            off = next((t for t in ts if not in_lane(*p[t][:2])), None)
        elif len(parts) == 5: off = ts[0]
        else: continue
        if off is None: continue
        still = next((a for a, b in zip(ts, ts[1:]) if a >= off and p[a][:2] == p[b][:2]), None)
        if still is None: continue
        sx, sz = p[still][:2]
        near = [q for q in PILLARS if beside(sx, sz, size, q)]
        if not near: continue
        px, pz = PILLARS[near[0]]
        kind = 'wave' if len(parts) == 4 else 'split'
        for a, b in zip(ts, ts[1:]):
            if b != a + 1 or a < off or b > still: continue
            A, B = p[a][:2], p[b][:2]
            if A == B: continue
            n += 1; c[(kind, 'all')] += 1
            STOP = (sx, sz)
            for name, o in rules(*A, size, px, pz).items():
                c[(kind, name)] += o == B
                if name == 'centre2_xz_corner' and o != B: miss[(kind, size, (B[0]-A[0], B[1]-A[1]), (o[0]-A[0], o[1]-A[1]))] += 1
tot = collections.Counter()
print(n, 'steps', {k: sum(v for kk, v in c.items() if kk[0]==k and kk[1]=='rect_xz') for k in ('wave','split')})
for kind in ('wave', 'split'):
    print(kind, ' '.join(f'{nm}:{c[(kind, nm)]}' for nm in sorted({k[1] for k in c})))
print(miss.most_common(15))
