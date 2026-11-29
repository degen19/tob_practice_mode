"""build_trends.py <out sequences.json> <out report.md> [strong=0.6]: rows<n>.json (blert_trends.py SEQ_JSON) into the sim's
sequences file {scale: {seat: {wave: [{label: share}, ...] per attack}}} (labels on >= 15% of rooms) and a report of the
trends: attacks where at least [strong] of Blert's top rooms hit the same target."""
import json, sys, statistics as st
from collections import Counter
STRONG = float(sys.argv[3]) if len(sys.argv) > 3 else 0.6
seq, lines, counts = {}, [], {}
for n in range(1, 6):
    rows = json.load(open(f'/home/claude/work/trends/rows{n}.json'))
    seq[str(n)] = {}
    lines.append(f'\n## Scale {n}\n')
    for seat, waves in rows.items():
        seq[str(n)][seat] = {}
        strong = 0
        out = []
        for w, rs in sorted(waves.items(), key=lambda x: int(x[0])):
            slots, marks = [], []
            for k in range(max(map(len, rs), default=0)):
                c = Counter(r[k].split(':')[0] for r in rs if len(r) > k)
                shares = {lab: round(m / len(rs), 3) for lab, m in c.items() if m / len(rs) >= 0.15}
                slots.append(shares)
                top, m = c.most_common(1)[0]
                if m / len(rs) >= STRONG:
                    strong += 1
                    hit = [r[k] for r in rs if len(r) > k and r[k].split(':')[0] == top]
                    wep = Counter(h.split(':')[1].split('@')[0] for h in hit).most_common(1)[0][0]
                    tick = st.median(int(h.split('@')[1]) for h in hit)
                    marks.append(f'#{k + 1} {top} ({wep} @{tick:+.0f}) {m / len(rs):.0%}')
            while slots and not slots[-1]:
                slots.pop()
            seq[str(n)][seat][w] = slots
            if marks:
                out.append(f'  - w{w}: ' + '; '.join(marks))
        counts[(n, seat)] = strong
        lines.append(f'**{seat}** ({len(waves.get("25", []))} rooms): {strong} trend attacks')
        lines += out
json.dump(seq, open(sys.argv[1], 'w'))
open(sys.argv[2], 'w').write('# Blert trends: attacks most of the top 50 rooms agree on (from 2 ticks before each wave)\n' + '\n'.join(lines) + '\n')
print(' '.join(f'{n}{s}:{c}' for (n, s), c in counts.items()))
