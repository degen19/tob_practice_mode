"""sweep.py: how Blert's nylocas move, across every room we have, against the server's rules (NyloSolo).

  A. destination: for each wave spawn (wave, lane, tile), which pillar its nylos end up beside, against our table's
  B. stop tile: where beside the pillar they stop, by approach side
  C. lane: ticks from spawn to the first tile off the lane, and the tile they leave it from
  D. speed: tiles moved per tick while walking
  E. steps: each step on the floor toward a pillar, against our stepToward (diagonal first, then x, then z)
  F. splits: ticks before a split's first step"""
import glob, json, re, sys, collections
sys.argv = ['x']
exec(open('/home/claude/work/replay/extract.py').read().split("if __name__ == '__main__':")[0])

ROOT = '/home/claude/tob_practice_mode/content/raids/tob-bloat/src/main/kotlin/org/rsmod/content/raids/tob/solo/NyloSolo.kt'
src = open(ROOT).read()
waves_src = src[src.index('W(', src.index('val WAVES')):]
TABLE = {}
for w, chunk in enumerate(re.findall(r'W\(\d+,(.*?)\)\s*,?\s*\n', waves_src)[:31], start=1):
    for lane, x, y, big, rot, tgt in re.findall(r'S\("(\w)", (\d+), (\d+), (true|false), "(\w+)", "(\w+)"\)', chunk):
        TABLE[(w, int(x), int(y), big == 'true')] = tgt
PILLARS = {'SW': (25, 18), 'NW': (25, 29), 'SE': (36, 18), 'NE': (36, 29)}
WE_Z, W_X, E_X, S_X, S_Z = range(24, 26), range(17, 26), range(38, 47), range(31, 33), range(9, 19)
FW_X, FW_Z, FN_X, FN_Z = range(26, 38), range(21, 29), range(28, 36), range(19, 31)


def tile_ok(x, z):
    return (z in WE_Z and (x in W_X or x in E_X)) or (x in S_X and z in S_Z) or (x in FW_X and z in FW_Z) or (x in FN_X and z in FN_Z)


def free(x, z, size):
    if not all(tile_ok(x + a, z + b) for a in range(size) for b in range(size)): return False
    return not any(x + size - 1 >= px and x <= px + 2 and z + size - 1 >= pz and z <= pz + 2 for px, pz in PILLARS.values())


def sign(v): return (v > 0) - (v < 0)


def step(fx, fz, tx, tz, size):
    dx, dz = sign(tx - fx), sign(tz - fz)
    for o in ((fx + dx, fz + dz), (fx + dx, fz), (fx, fz + dz)):
        if o != (fx, fz) and free(*o, size): return o
    here = max(abs(fx - tx), abs(fz - tz))
    best = None
    for a in (-1, 0, 1):
        for b in (-1, 0, 1):
            o = (fx + a, fz + b)
            if o == (fx, fz) or not free(*o, size) or max(abs(o[0] - tx), abs(o[1] - tz)) > here: continue
            k = max(abs(o[0] - tx), abs(o[1] - tz)) * 2 + abs(o[0] - tx) + abs(o[1] - tz)
            if best is None or k < best[0]: best = (k, o)
    return best[1] if best else (fx, fz)


def beside(x, z, size, p):
    px, pz = PILLARS[p]
    ax = x + size - 1 >= px and x <= px + 2
    az = z + size - 1 >= pz and z <= pz + 2
    return (ax and (z + size == pz or z == pz + 3)) or (az and (x + size == px or x == px + 3))


def in_lane(x, z): return (z in WE_Z and (x in W_X or x in E_X)) or (x in S_X and z in S_Z)


files = [] if __import__('os').environ.get('WIDE_ONLY') else glob.glob('/home/claude/blertdata/replay/*/*/*.json') + glob.glob('/home/claude/blertdata/nylo/*/*.json') + glob.glob('/home/claude/blertdata/tome/*/*.json') + (glob.glob('/home/claude/blertdata/wide/*/*.json.gz') if __import__('os').environ.get('WIDE') else [])
dest = collections.defaultdict(collections.Counter); stop = collections.Counter(); lane_exit = collections.Counter()
speed = collections.Counter(); agree = collections.Counter(); miss = collections.Counter(); split_wait = collections.Counter()
rooms = 0
files += glob.glob('/home/claude/blertdata/wide/*/*.json.gz') if __import__('os').environ.get('WIDE_ONLY') else []
for f in files:
    try: s = extract(f)
    except Exception: continue
    rooms += 1
    for k, p in s['npos'].items():
        ts = sorted(p)
        if len(ts) < 4: continue
        size = p[ts[0]][2]
        parts = k.split(':')
        if len(parts) == 4 and parts[0] != 'wNone':
            w, x0, z0, big = int(parts[0][1:]), int(parts[1]), int(parts[2]), parts[3] == 'B'
            tgt = TABLE.get((w, x0, z0, big))
            if tgt is None or tgt == 'A': continue
            off = next((t for t in ts if not in_lane(*p[t][:2])), None)
            if off is None: continue
            lane_exit[(off - ts[0])] += 1
            still = next((a for a, b in zip(ts, ts[1:]) if a >= off and p[a][:2] == p[b][:2]), None)
            if still is None: continue
            sx, sz = p[still][:2]
            near = [q for q in PILLARS if beside(sx, sz, size, q)]
            d = near[0] if near else 'none'
            dest[(w, x0, z0, big, tgt)][d] += 1
            if near:
                px, pz = PILLARS[d]
                stop[(d, sx - px, sz - pz, size)] += 1
            for a, b in zip(ts, ts[1:]):
                if b != a + 1 or a < off or b > still: continue
                (ax, az), (bx, bz) = p[a][:2], p[b][:2]
                speed[max(abs(bx - ax), abs(bz - az))] += 1
                if (ax, az) == (bx, bz) or not near: continue
                px, pz = PILLARS[d]
                want = step(ax, az, px + 1, pz + 1, size)
                ok = want == (bx, bz)
                agree[ok] += 1
                if not ok: miss[((bx - ax, bz - az), (want[0] - ax, want[1] - az), 'big' if size == 2 else 'small')] += 1
        elif len(parts) == 5:
            first_move = next((b for a, b in zip(ts, ts[1:]) if p[a][:2] != p[b][:2]), None)
            if first_move is not None: split_wait[first_move - ts[0]] += 1
print(rooms, 'rooms')
print('\nA. destination per wave spawn (ours -> Blert):')
fixed = tot = 0
for key in sorted(dest):
    c = dest[key]; n = sum(c.values()); top = c.most_common(1)[0]
    tot += n; fixed += c[key[4]]
    if n >= 20: print(f'   w{key[0]} {"big" if key[3] else "small"} @{key[1]},{key[2]} ours {key[4]}: ' + ' '.join(f'{q}:{v * 100 // n}%' for q, v in c.most_common()))
print(f'   overall our pillar matches Blert {fixed}/{tot} = {100 * fixed / tot:.0f}%')
print('\nB. stop tile beside the pillar (pillar, dx, dz, size): top', stop.most_common(16))
print('\nC. ticks from spawn to leaving the lane:', sorted(lane_exit.items())[:25])
print('\nD. tiles per tick while walking:', sorted(speed.items()))
print(f'\nE. steps matching our stepToward: {agree[True]}/{agree[True] + agree[False]}')
print('   misses (Blert step, ours, size):', miss.most_common(12))
print('\nF. ticks before a split first moves:', sorted(split_wait.items())[:15])
