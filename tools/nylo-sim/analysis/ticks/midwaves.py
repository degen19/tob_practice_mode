"""midwaves.py <blert rows json> <bot trace> [from] [to]: per seat, attacks a room in waves [from]-[to] by target type
(split, old = an earlier wave's, new = this wave's; B big, s small) and weapon, Blert vs bots."""
import json, sys
from collections import Counter, defaultdict
rows = json.load(open(sys.argv[1])); A, B = (int(sys.argv[3]), int(sys.argv[4])) if len(sys.argv) > 4 else (19, 30)
def kind(label):
    if label.startswith('split'): return 'split'
    big = 'B' in label.split('(')[0][3:] if label.startswith('old') else ('B' in label[3:])
    return ('old' if label.startswith('old') else 'new') + ('B' if big else 's')
def tally(seq_by_room):
    t, w = Counter(), Counter()
    for attacks in seq_by_room:
        for lab, wep in attacks: t[kind(lab)] += 1; w[wep] += 1
    return t, w
blert = defaultdict(list)
for seat, waves in rows.items():
    per_room = defaultdict(list)
    for wv, rs in waves.items():
        if not A <= int(wv) <= B: continue
        for i, r in enumerate(rs): per_room[i] += [(a.split(':')[0], a.split(':')[1].split('@')[0]) for a in r]
    blert[seat] = list(per_room.values())
bots = defaultdict(lambda: defaultdict(list))
for l in open(sys.argv[2], errors='ignore'):
    if not l.startswith('nyloswing '): continue
    f = l.split()
    if len(f) < 7 or not f[3].isdigit() or not A <= int(f[3]) <= B: continue
    bots[f[2]][f[1]].append((f[5], f[6].lower()))
for seat in sorted(blert):
    bt, bw = tally(blert[seat]); n = max(len(blert[seat]), 1)
    ot, ow = tally(bots[seat].values()); m = max(len(bots[seat]), 1)
    fmt = lambda c, k: ', '.join(f'{a} {b / k:.1f}' for a, b in c.most_common(6))
    print(f'{seat}: Blert {sum(bt.values()) / n:.1f} attacks a room ({fmt(bt, n)}) | weapons {fmt(bw, n)}')
    print(f'{" " * len(seat)}  bots  {sum(ot.values()) / m:.1f} attacks a room ({fmt(ot, m)}) | weapons {fmt(ow, m)}')
