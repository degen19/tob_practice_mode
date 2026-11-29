"""critical.py <scale> [seat] [share=0.6] [within=0.8]: Blert's critical attacks per seat: the slots where at least
[share] of the top rooms hit the same target, with the tile they stand on (modal, and how many stood within a tile
of it) and the median tick from the wave's spawn. Writes critical<scale>.json {seat: [{wave, k, label, weapon, at, x, y}]}."""
import json, sys, statistics as st
from collections import Counter, defaultdict
n = int(sys.argv[1]); only = sys.argv[2] if len(sys.argv) > 2 and sys.argv[2] != '-' else None
SHARE = float(sys.argv[3]) if len(sys.argv) > 3 else 0.6; WITHIN = float(sys.argv[4]) if len(sys.argv) > 4 else 0.8
rows = json.load(open(f'/home/claude/work/trends2/rows{n}.json'))
out = defaultdict(list)
for seat, waves in rows.items():
    if only and seat != only: continue
    for w, rs in sorted(waves.items(), key=lambda x: int(x[0])):
        for k in range(max(map(len, rs), default=0)):
            c = Counter(r[k].split(':')[0] for r in rs if len(r) > k)
            top, m = c.most_common(1)[0]
            if m / len(rs) < SHARE: continue
            hit = [r[k] for r in rs if len(r) > k and r[k].split(':')[0] == top]
            tiles = Counter(h.split('#')[1] for h in hit)
            tx, ty = map(int, tiles.most_common(1)[0][0].split(','))
            near = sum(v for t, v in tiles.items() if max(abs(int(t.split(',')[0]) - tx), abs(int(t.split(',')[1]) - ty)) <= 1) / m
            at = st.median(int(h.split('@')[1].split('#')[0]) for h in hit)
            wep = Counter(h.split(':')[1].split('@')[0] for h in hit).most_common(1)[0][0]
            mark = '' if near >= WITHIN else '  (tile loose)'
            print(f'{seat} w{w:>2} #{k + 1} {top:<14} {wep:<8} @{at:+.0f} from {tx},{ty} ({m / len(rs):.0%} agree, {near:.0%} within a tile){mark}')
            if near >= WITHIN:
                out[seat].append({'wave': int(w), 'k': k, 'label': top, 'weapon': wep, 'at': at, 'x': tx, 'y': ty})
json.dump(out, open(f'/home/claude/work/trends2/critical{n}.json', 'w'))
