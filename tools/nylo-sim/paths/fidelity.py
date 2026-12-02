"""fidelity.py GLOB: movement measures from npc updates alone (type 8), comparable between Blert and our recordings.
Per size, off the lanes: steps whose SW lands on a standing live nylo's SW, steps that double back, ticks from leaving
a lane to standing still beside a pillar (median, 90th), and the share that settle on a tile another nylo also holds."""
import sys, glob, json, gzip, collections, statistics as st
BIG = {8345, 8346, 8347, 8351, 8352, 8353}
PILLARS = [(25, 18), (25, 29), (36, 18), (36, 29)]
def lane(x, z): return (z in (24, 25) and (17 <= x <= 25 or 38 <= x <= 46)) or (x in (31, 32) and 9 <= z <= 18)
def gap(x, z, s, p): return max(max(p[0] - (x + s - 1), x - (p[0] + 2), 0), max(p[1] - (z + s - 1), z - (p[1] + 2), 0))
c = collections.Counter(); approach = collections.defaultdict(list); rooms = 0
for f in glob.glob(sys.argv[1]):
    if f.endswith('.jsonl'): ev = [json.loads(l) for l in open(f)]
    else: ev = json.load(gzip.open(f, 'rt') if f.endswith('.gz') else open(f))
    pos = collections.defaultdict(dict); rooms += 1
    for e in ev:
        if e.get('type') != 8 or 'npc' not in e: continue
        n = e['npc']; i = n.get('id', 0)
        if not 8342 <= i <= 8353: continue
        pos[e['tick']][n['roomId']] = (e['xCoord'] - 3264, e['yCoord'] - 4224, 2 if i in BIG else 1, (n.get('hitpoints') or 0) >> 16)
    tracks = collections.defaultdict(dict)
    for t, d in pos.items():
        for k, v in d.items(): tracks[k][t] = v
    for k, tr in tracks.items():
        ts = sorted(tr); size = tr[ts[0]][2]
        off = next((t for t in ts if not lane(*tr[t][:2])), None)
        if off is None: continue
        settle = next((ts[j] for j in range(len(ts) - 3) if ts[j] >= off and ts[j + 3] == ts[j] + 3 and all(tr[ts[j + q]][:2] == tr[ts[j]][:2] for q in range(4)) and any(gap(*tr[ts[j]][:2], size, p) == 1 for p in PILLARS)), None)
        if settle is not None and tr[settle][3] > 0:
            approach[size].append(settle - off)
            x, z = tr[settle][:2]
            c[(size, 'settled')] += 1
            if any(k2 != k and v[3] > 0 and (v[0], v[1]) == (x, z) for k2, v in pos[settle].items()): c[(size, 'settled on another SW')] += 1
        for t in ts:
            if t - 1 not in tr or t < off or (settle is not None and t > settle) or tr[t][3] <= 0: continue
            A, B = tr[t - 1][:2], tr[t][:2]
            if A == B: continue
            c[(size, 'steps')] += 1
            if any(k2 != k and v[3] > 0 and (v[0], v[1]) == B and pos[t].get(k2, (None, None))[:2] == v[:2] for k2, v in pos[t - 1].items()): c[(size, 'onto a standing SW')] += 1
            if t - 2 in tr and tr[t - 2][:2] == B: c[(size, 'doubled back')] += 1
print(rooms, 'rooms')
for size in (1, 2):
    a = sorted(approach[size]); s = c[(size, 'steps')] or 1; d = c[(size, 'settled')] or 1
    print(f"  {'small' if size == 1 else 'big'}: onto a standing SW {c[(size, 'onto a standing SW')] * 100 / s:.1f}%, doubled back {c[(size, 'doubled back')] * 100 / s:.1f}%, lane to settled median {st.median(a) if a else 0} 90th {a[int(len(a) * 0.9)] if a else 0}, settled on another SW {c[(size, 'settled on another SW')] * 100 / d:.1f}%")
