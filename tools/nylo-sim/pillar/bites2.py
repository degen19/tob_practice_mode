"""bites.py DIR: how often a nylo standing beside a pillar animates, by animation id (bites a nylo-tick)."""
import json, glob, sys, collections
NYLO = set(range(8342, 8358)); BIG = set(range(8348, 8354))
anim = collections.Counter(); adj = 0; last = {}; gaps = collections.Counter()
for f in sorted(glob.glob(sys.argv[1] + '/*.jsonl')):
    for l in open(f):
        if '8358' not in l: continue
        d = json.loads(l)
        if d.get('type') != 'tick': continue
        npcs = d.get('npcs', [])
        pil = [n for n in npcs if n.get('id') == 8358]
        if not pil: continue
        near = set()
        for n in npcs:
            if n.get('id') not in NYLO: continue
            x, z = n['pos'][0], n['pos'][1]; s = 2 if n['id'] in BIG else 1
            for p in pil:
                px, pz = p['pos'][0], p['pos'][1]
                if max(max(px - (x + s - 1), x - (px + 2), 0), max(pz - (z + s - 1), z - (pz + 2), 0)) == 1: near.add(n['i'])
        adj += len(near)
        for e in d.get('ev', []):
            if e.get('e') == 'anim' and isinstance(e.get('actor'), dict) and e['actor'].get('n') in near:
                anim[e['anim']] += 1
                if e['anim'] in (8004, 7990, 8001):
                    k = (f, e['actor']['n']); t = d['t']
                    if k in last: gaps[t - last[k]] += 1
                    last[k] = t
print(adj, 'nylo-ticks beside a pillar')
for a, v in anim.most_common(10): print(a, v, f'{v / adj:.4f} a nylo-tick')
print('ticks between bites:', sorted(gaps.items())[:12])
