"""splits.py SCALE: where Blert's splits go - for each split, the pillar it ends up beside (the nearest one to where it
stops moving) against the pillar nearest where it spawned, and how often it goes after a player instead."""
import sys, glob, collections
sys.argv = ['x']
exec(open('/home/claude/work/replay/extract.py').read().split("if __name__ == '__main__':")[0])
P = {'SW': (25, 18), 'NW': (25, 29), 'SE': (36, 18), 'NE': (36, 29)}
def centre(name): x, z = P[name]; return x + 1, z + 1
def nearest(x, z): return min(P, key=lambda n: abs(centre(n)[0] - x) + abs(centre(n)[1] - z))
c = collections.Counter(); ex = []
for f in glob.glob('/home/claude/blertdata/replay/3/*/*.json')[:30]:
    s = extract(f)
    for k, st in s['splits'].items():
        p = s['npos'].get(k, {})
        ticks = sorted(p)
        if len(ticks) < 6: continue
        x0, z0, _ = p[ticks[0]]
        still = next((t for a, t in zip(ticks, ticks[1:]) if p[a][:2] == p[t][:2]), ticks[-1])
        x1, z1, _ = p[still]
        a, b = nearest(x0, z0), nearest(x1, z1)
        c['same' if a == b else 'other'] += 1
        if a != b and len(ex) < 6: ex.append((k, (x0, z0), a, (x1, z1), b))
print(c); [print(e) for e in ex]
