"""stalls.py SIZE LOGGLOB: stalls by wave, Blert's fast quarter (type 121 events, the wave stalled before) vs ours
(nylostall trace), per room; and the boss's spawn tick distribution."""
import sys, json, gzip, re, glob, collections
size = int(sys.argv[1])
L = json.load(open(f'/home/claude/blertdata/wide/{size}/list.json'))
cut = sorted(r['ticks'] for r in L)[len(L) // 4]
b = collections.Counter(); br = 0
for r in L:
    if r['ticks'] > cut: continue
    br += 1
    ev = json.load(gzip.open(f"/home/claude/blertdata/wide/{size}/{r['uuid']}.json.gz", 'rt'))
    for e in ev:
        if e.get('type') == 121: b[(e.get('nyloWave') or {}).get('wave', 0)] += 1
o = collections.Counter(); orooms = 0
for f in glob.glob(sys.argv[2]):
    txt = open(f, errors='ignore').read()
    orooms += len(set(re.findall(r'^nyloswing (\S+) ', txt, re.M)))
    for m in re.finditer(r'^nylostall \S+ .*?w(\d+)', txt, re.M): o[int(m.group(1))] += 1
print(f'stalls a room by wave, Blert fast quarter ({br}) / ours ({orooms}):')
print('  ' + ', '.join(f'w{w} {b[w] / br:.2f}/{o[w] / max(1, orooms):.2f}' for w in sorted(set(b) | set(o)) if b[w] / br >= 0.05 or o[w] / max(1, orooms) >= 0.05))
print(f'  total {sum(b.values()) / br:.2f} / {sum(o.values()) / max(1, orooms):.2f}')
