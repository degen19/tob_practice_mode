"""firstbite.py DIR: ticks from a nylo arriving beside a pillar (first tick beside it) to its first bite animation."""
import json, glob, sys, collections
NYLO = set(range(8342, 8354)); BIG = {8345, 8346, 8347, 8351, 8352, 8353}; BITES = {8004, 7990, 8001}
def gap(x, z, s, p): return max(max(p[0] - (x + s - 1), x - (p[0] + 2), 0), max(p[1] - (z + s - 1), z - (p[1] + 2), 0))
c = collections.Counter()
for f in sorted(glob.glob(sys.argv[1] + '/*.jsonl')):
    arrived = {}; done = set()
    for l in open(f):
        if '8358' not in l: continue
        d = json.loads(l)
        if d.get('type') != 'tick': continue
        t = d['t']; pil = [n for n in d.get('npcs', []) if n.get('id') == 8358]
        for n in d.get('npcs', []):
            if n.get('id') not in NYLO or n['i'] in arrived or n['i'] in done: continue
            s = 2 if n['id'] in BIG else 1
            if any(gap(n['pos'][0], n['pos'][1], s, p['pos']) == 1 for p in pil): arrived[n['i']] = t
        for e in d.get('ev', []):
            a = e.get('actor') if isinstance(e.get('actor'), dict) else {}
            if e.get('e') == 'anim' and e.get('anim') in BITES and a.get('n') in arrived:
                c[t - arrived.pop(a['n'])] += 1; done.add(a['n'])
tot = sum(c.values())
print(tot, 'first bites; ticks after arriving:', ', '.join(f'{k}:{v * 100 // tot}%' for k, v in sorted(c.items())[:10]))
