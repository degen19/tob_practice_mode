"""compare.py <blert.json> <sim.json>: where Blert's teams agree on an attack (target, by its slot in the wave) and the bots don't."""
import json, sys, statistics as st
from collections import Counter
b, s = json.load(open(sys.argv[1])), json.load(open(sys.argv[2]))
tgt = lambda x: x.split(':')[0]
wep = lambda x: x.split(':')[1].split('@')[0]
tick = lambda x: int(x.split('@')[1])
for seat in b:
    print(f'== {seat}')
    for w in sorted(b[seat], key=int):
        rb, rs = b[seat][w], s.get(seat, {}).get(w, [])
        for k in range(4):
            cb = Counter(tgt(r[k]) for r in rb if len(r) > k)
            if not cb:
                break
            top, n = cb.most_common(1)[0]
            share = n / len(rb)
            if share < 0.6:
                continue
            hits = [r[k] for r in rs if len(r) > k and tgt(r[k]) == top]
            anyk = sum(any(tgt(x) == top for x in r) for r in rs)
            sb = [r[k] for r in rb if len(r) > k and tgt(r[k]) == top]
            mark = 'OK ' if rs and len(hits) / len(rs) >= 0.5 else 'MISS'
            print(f"  {mark} w{w} #{k + 1} {top} ({Counter(wep(x) for x in sb).most_common(1)[0][0]} @{st.median(map(tick, sb)):+.0f}) blert {share:.0%} | bots same slot {len(hits) / max(len(rs), 1):.0%}, anywhere in first 4 {anyk / max(len(rs), 1):.0%}"
                  + (f" | bots' #{k + 1}: {Counter(tgt(r[k]) for r in rs if len(r) > k).most_common(1)[0][0]}" if mark == "MISS" and any(len(r) > k for r in rs) else ""))
