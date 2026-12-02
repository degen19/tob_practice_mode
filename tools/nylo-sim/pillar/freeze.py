"""freeze.py DIR: what a freeze does to a nylo biting a pillar. For each spotanim on a nylo that was biting (a bite in
the 6 ticks before), the ticks until its next bite, by spotanim id; and how many ticks between bites otherwise."""
import json, glob, sys, collections
NYLO = set(range(8342, 8354)); BITES = {8004, 7990, 8001}
gaps = collections.defaultdict(collections.Counter)
for f in sorted(glob.glob(sys.argv[1] + '/*.jsonl')):
    last = {}; pend = {}
    for l in open(f):
        if '8358' not in l: continue
        d = json.loads(l)
        if d.get('type') != 'tick': continue
        t = d['t']; ids = {n['i']: n['id'] for n in d.get('npcs', [])}
        for e in d.get('ev', []):
            a = e.get('actor') if isinstance(e.get('actor'), dict) else {}
            n = a.get('n')
            if n is None or ids.get(n) not in NYLO: continue
            if e.get('e') == 'spotanim' and n in last and t - last[n] <= 6:
                for sp in e.get('spots', []): pend[n] = (t, sp[0])
            if e.get('e') == 'anim' and e.get('anim') in BITES:
                if n in pend: gaps[pend[n][1]][t - pend[n][0]] += 1; del pend[n]
                last[n] = t
for sp, c in sorted(gaps.items(), key=lambda x: -sum(x[1].values()))[:6]:
    tot = sum(c.values())
    print(f'spotanim {sp}: {tot} biting nylos; ticks to next bite: ' + ', '.join(f'{k}:{v}' for k, v in sorted(c.items(), key=lambda x: -x[1])[:8]))
