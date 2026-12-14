"""compare_replay.py REAL.json REPLAY.log: a replayed Nylocas room against the real one it came from (recorder_extract.py).

Per nylo, for every tick both are alive: whether it stands on the real tile, how far off it is, and the first tick it
leaves the real path; when it first reaches its pillar (stands still beside it); and the pillars' health (%) side by side
at each wave. Aggressive nylos (no pillar) are counted apart."""
import json, re, sys, statistics as st
from collections import defaultdict, Counter

PILLARS = {'SW': (25, 18), 'NW': (25, 29), 'SE': (36, 18), 'NE': (36, 29)}

real = json.load(open(sys.argv[1]))
ours, pill = defaultdict(dict), defaultdict(dict)
for line in open(sys.argv[2], errors='ignore'):
    m = re.match(r'nylotrace b(-?\d+) (.*?) \| (.*)', line.strip())
    if not m:
        continue
    b = int(m.group(1))
    for tok in m.group(2).split():
        k, xz = tok.rsplit('@', 1)
        x, z = xz.split(',')
        # traced before the tick's moves: where it stood at the end of the tick before
        ours[k][b - 1] = (int(x), int(z))
    for tok in m.group(3).split():
        n, h = tok.split('=')
        pill[n][b - 1] = int(h)
rn = {k: {int(t): tuple(v) for t, v in s.items()} for k, s in real['nylos'].items()}
size = lambda k: 2 if k.split(':')[3].startswith('B') and k.count(':') == 3 else 1


def beside(x, z, s):
    for px, pz in PILLARS.values():
        dx = max(px - (x + s - 1), x - (px + 2), 0)
        dz = max(pz - (z + s - 1), z - (pz + 2), 0)
        if max(dx, dz) == 1:
            return True
    return False


def arrival(path, s):
    ts = sorted(path)
    for a, b in zip(ts, ts[1:]):
        if path[a] == path[b] and beside(*path[a], s):
            return a
    return None


same = Counter()
offs = []
leave = []
arr = []
per_kind = defaultdict(lambda: Counter())
for k, rp in rn.items():
    op = ours.get(k)
    if not op:
        continue
    kind = 'split' if k.count(':') > 3 else ('big' if k.endswith(':B') else 'small')
    common = sorted(set(rp) & set(op))
    if not common:
        continue
    left = None
    for t in common:
        d = max(abs(rp[t][0] - op[t][0]), abs(rp[t][1] - op[t][1]))
        same['same' if d == 0 else 'off'] += 1
        per_kind[kind]['same' if d == 0 else 'off'] += 1
        offs.append(d)
        if d > 0 and left is None:
            left = t - common[0]
    leave.append((kind, left))
    ra, oa = arrival(rp, size(k)), arrival(op, size(k))
    if ra is not None and oa is not None:
        arr.append((kind, oa - ra, k))

print(f"{real['source']}: {len(rn)} real nylos, {len(ours)} replayed, {sum(1 for k in rn if k in ours)} matched by key")
tot = sum(same.values())
print(f"  tiles: on the real tile {same['same']}/{tot} ({100 * same['same'] / max(tot, 1):.0f}%), off by 1: {offs.count(1)}, 2: {offs.count(2)}, 3+: {sum(1 for o in offs if o >= 3)}")
for kind, c in sorted(per_kind.items()):
    n = sum(c.values())
    print(f"    {kind:5} {100 * c['same'] / n:.0f}% of {n} nylo-ticks on the real tile")
for kind in ('small', 'big', 'split'):
    ls = [l for kk, l in leave if kk == kind]
    if not ls:
        continue
    never = sum(1 for l in ls if l is None)
    early = [l for l in ls if l is not None]
    print(f"    {kind:5} first step off the real path: never {never}/{len(ls)}, else median tick {st.median(early) if early else '-'} of its life")
for kind in ('small', 'big', 'split'):
    ds = [d for kk, d, _ in arr if kk == kind]
    if ds:
        c = Counter(max(-3, min(3, d)) for d in ds)
        print(f"  pillar arrival, ours minus real ({kind}, {len(ds)}): median {st.median(ds):+}, " + ' '.join(f"{d:+}:{c[d]}" for d in sorted(c)))
# pillars at each wave tick (real %, ours %)
start = {n: max(v.values()) for n, v in pill.items() if v}
print("  pillar health % at waves (real / ours):")
for w in (5, 10, 15, 20, 25, 31):
    t = real['wave_at'].get(str(w))
    if t is None:
        continue
    row = []
    for n in ('NW', 'NE', 'SW', 'SE'):
        rs = real['pillars'].get(n, {})
        rv = next((v for tt, v in sorted(((int(a), b) for a, b in rs.items()), reverse=True) if tt <= t), None)
        os_ = pill.get(n, {})
        ov = next((v for tt, v in sorted(os_.items(), reverse=True) if tt <= t), None)
        row.append(f"{n} {rv if rv is not None else '-'}/{round(100 * ov / start[n]) if ov is not None and start.get(n) else '-'}")
    print(f"    wave {w:2} (t{t}): " + '  '.join(row))
end_t = max(max(v) for v in rn.values() if v)
row = []
for n in ('NW', 'NE', 'SW', 'SE'):
    rs = real['pillars'].get(n, {})
    rv = next((v for tt, v in sorted(((int(a), b) for a, b in rs.items()), reverse=True)), None)
    os_ = pill.get(n, {})
    ov = next((v for tt, v in sorted(os_.items(), reverse=True)), None)
    row.append(f"{n} {rv}/{round(100 * ov / start[n]) if ov is not None and start.get(n) else '-'}")
print("    end:            " + '  '.join(row))
