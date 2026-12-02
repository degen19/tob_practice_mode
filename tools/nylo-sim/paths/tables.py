"""tables.py OUT.tsv: where live nylos stop beside their pillar, as weighted tiles -
  wave spawns: per (wave, spawn tile, size, pillar), the tiles they stop on (>= 3% and >= 2 stops each)
  splits: per (pillar, the side of it they come from, size), the same."""
import sys, glob, collections
OUT = sys.argv[1]
exec(open('sweep.py').read().split("files = [] if")[0])
def gap(x, z, size, p):
    px, pz = PILLARS[p]
    return max(max(px - (x + size - 1), x - (px + 2), 0), max(pz - (z + size - 1), z - (pz + 2), 0))
def side(x, z, p):
    px, pz = PILLARS[p]; cx, cz = px + 1, pz + 1
    return ('S' if z < cz - 1 else 'N' if z > cz + 1 else '') + ('W' if x < cx - 1 else 'E' if x > cx + 1 else '') or 'X'
files = glob.glob('/home/claude/blertdata/replay/*/*/*.json') + glob.glob('/home/claude/blertdata/nylo/*/*.json') + glob.glob('/home/claude/blertdata/tome/*/*.json') + (glob.glob('/home/claude/blertdata/wide/*/*.json.gz') if __import__('os').environ.get('WIDE') else [])
wave = collections.defaultdict(collections.Counter); split = collections.defaultdict(collections.Counter)
for f in files:
    try: s = extract(f)
    except Exception: continue
    for k, p in s['npos'].items():
        parts = k.split(':')
        if parts[0] == 'wNone': continue
        ts = sorted(p); size = p[ts[0]][2]
        hs = s['hp'].get(k, []); hp_at = lambda t: next((h for tt, h in reversed(hs) if tt <= t), 1)
        still = next((ts[i] for i in range(len(ts) - 3) if ts[i] - ts[0] >= 3 and all(p[ts[i + j]][:2] == p[ts[i]][:2] for j in range(4)) and all(hp_at(ts[i] + j) > 0 for j in range(4))), None)
        if still is None: continue
        sx, sz = p[still][:2]
        near = [q for q in PILLARS if gap(sx, sz, size, q) == 1 and beside(sx, sz, size, q)]
        if not near: continue
        if len(parts) == 4:
            key = (int(parts[0][1:]), int(parts[1]), int(parts[2]), size, near[0])
            if TABLE.get((key[0], key[1], key[2], size == 2)) == near[0]: wave[key][(sx, sz)] += 1
        elif len(parts) == 5:
            x0, z0 = p[ts[0]][:2]
            split[(near[0], side(x0, z0, near[0]), size)][(sx, sz)] += 1
with open(OUT, "w") as out:
    out.write("# kind\\twave/pillar\\tspawn/side\\tsize\\tpillar\\tx\\tz\\tweight - where live nylos stop beside their pillar (Blert)\\n")
    for (w, x, z, size, pil), c in sorted(wave.items()):
        n = sum(c.values())
        for (tx, tz), v in c.most_common():
            if v >= 2 and v / n >= 0.03: out.write(f"stopw\\t{w}\\t{x},{z}\\t{size}\\t{pil}\\t{tx}\\t{tz}\\t{v}\\n")
    for (pil, sd, size), c in sorted(split.items()):
        n = sum(c.values())
        for (tx, tz), v in c.most_common():
            if v >= 2 and v / n >= 0.03: out.write(f"stops\\t{pil}\\t{sd}\\t{size}\\t{pil}\\t{tx}\\t{tz}\\t{v}\\n")
print(len(wave), 'wave spawns', sum(sum(c.values()) for c in wave.values()), 'stops;', len(split), 'split groups', sum(sum(c.values()) for c in split.values()), 'stops')
for key in sorted(split)[:8]: print(key, split[key].most_common(5))
