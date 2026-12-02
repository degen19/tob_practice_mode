"""freeze_blert.py N: how long a barraged nylo stays put, from Blert. For a barrage (attack 37 or other *BARRAGE) on a
nylo that was walking (moved in the tick before) and survived it: ticks from the barrage until it moves again."""
import sys, json, glob, collections
ARGV = list(sys.argv)
exec(open('/home/claude/work/paths/sweep.py').read().split("files = [] if")[0])
D = {d['protoId']: d['name'] for d in json.load(open('/home/claude/work/replay/attack_definitions.json'))}
files = sorted(glob.glob('/home/claude/blertdata/wide/*/*.json.gz'))
files = files[::max(1, len(files) // int(ARGV[1]))]
c = collections.Counter()
for f in files:
    try: s = extract(f)
    except Exception: continue
    for t, pi, proto, w, key, name, cat in s['attacks']:
        if 'BARRAGE' not in (D.get(proto, name) or '') or key not in s['npos']: continue
        p = s['npos'][key]
        if t - 1 not in p or t not in p or p[t - 1][:2] == p[t][:2]: continue
        hs = s['hp'].get(key, []); dead = next((tt for tt, h in hs if h <= 0), None)
        if dead is not None and dead <= t + 40: continue
        here = p[t][:2]; still = None
        for u in range(t + 1, t + 60):
            if u not in p: break
            if p[u][:2] != here:
                if still is None: still = u - t
                break
            here = p[u][:2]
        c[still if still is not None else 'gone'] += 1
tot = sum(c.values())
print(tot, 'barraged walking nylos that lived; ticks until they moved again:', ', '.join(f'{k}:{v}' for k, v in sorted(c.items(), key=lambda x: -x[1])[:10]))
