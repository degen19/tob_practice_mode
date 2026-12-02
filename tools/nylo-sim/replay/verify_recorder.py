"""verify.py ROOM.jsonl: checks the Nylocas engine fixes against a tob-recorder room (client side, every tick).

  1. big/small expiry: age from spawn to the tick an unhurt nylo dies (death event / despawn), and when its splits appear
  2. the wave check's count: each 4-tick check's count by the fixed rule against whether the next wave spawned
  3. split delay after a kill: big death -> its splits' spawn
  4. split pillars: nearest pillar to spawn against nearest pillar where the split first stops
  5. hits: hitsplats on nylos (tome timing, if any tome casts)"""
import json, sys
from collections import defaultdict, Counter

SMALL = {8342, 8343, 8344, 8348, 8349, 8350}
BIG = {8345, 8346, 8347, 8351, 8352, 8353}
NYLO = SMALL | BIG
OX, OY = 3264, 4224
PILLARS = {'SW': (25, 18), 'NW': (25, 29), 'SE': (36, 18), 'NE': (36, 29)}

recs = [json.loads(l) for l in open(sys.argv[1])]
ticks = [r for r in recs if r.get('type') == 'tick']
t0 = ticks[0]['t']
spawn, gone, died, first_pos, path, kind, ids = {}, {}, {}, {}, defaultdict(dict), {}, defaultdict(set)
hits = defaultdict(list)
for r in ticks:
    t = r['t'] - t0
    for e in r.get('ev', []):
        if e['e'] == 'npc_spawn' and e['id'] in NYLO:
            spawn.setdefault(e['i'], t); first_pos.setdefault(e['i'], (e['pos'][0] - OX, e['pos'][1] - OY)); kind[e['i']] = 'B' if e['id'] in BIG else 's'
        if e['e'] == 'npc_despawn' and e['i'] in spawn:
            gone.setdefault(e['i'], (t, e.get('dead')))
        if e['e'] == 'death' and isinstance(e.get('actor'), dict) and e['actor'].get('n') in spawn:
            died.setdefault(e['actor']['n'], t)
        if e['e'] == 'hitsplat' and isinstance(e.get('actor'), dict) and e['actor'].get('n') in spawn:
            hits[e['actor']['n']].append((t, e.get('amt'), e.get('type'), e.get('mine')))
    for n in r.get('npcs', []):
        if n['id'] in NYLO:
            path[n['i']][t] = (n['pos'][0] - OX, n['pos'][1] - OY); ids[n['i']].add(n['id'])
            if n['i'] not in spawn:
                spawn[n['i']] = t; first_pos[n['i']] = path[n['i']][t]; kind[n['i']] = 'B' if n['id'] in BIG else 's'

# a big's splits: smalls that appear on its death tile within 10 ticks of it going
def splits_of(b):
    end = gone.get(b, (None,))[0]
    if end is None: return []
    bx, bz = list(path[b].values())[-1]
    return sorted(i for i in spawn if kind[i] == 's' and end - 2 <= spawn[i] <= end + 10 and bx - 1 <= first_pos[i][0] <= bx + 2 and bz - 1 <= first_pos[i][1] <= bz + 2 and spawn[i] > spawn[b])
hurt = {i for i, h in hits.items() if any(a and a > 0 for _, a, _, _ in h)}

print('1. expiry (nylos never hit):')
ages = Counter()
for i, s in spawn.items():
    if i in hurt or i not in gone: continue
    end = died.get(i, gone[i][0])
    ages[(kind[i], end - s, gone[i][0] - s)] += 1
for (k, d, g), c in sorted(ages.items()): print(f'   {"big" if k == "B" else "small"}: death at age {d}, gone at age {g}  x{c}')
print('   big splits after expiry:', Counter(spawn[k] - spawn[b] for b in spawn if kind[b] == 'B' and b not in hurt for k in splits_of(b)))

print('3. split delay after a kill (big death -> splits):')
print('  ', Counter(min(spawn[k] for k in splits_of(b)) - died[b] for b in spawn if kind[b] == 'B' and b in hurt and b in died and splits_of(b)))

print('4. split pillars (spawn side -> where it first stops):')
def nearest(x, z): return min(PILLARS, key=lambda n: abs(PILLARS[n][0] + 1 - x) + abs(PILLARS[n][1] + 1 - z))
trans = Counter()
for b in spawn:
    if kind[b] != 'B': continue
    for k in splits_of(b):
        p = path[k]; ts = sorted(p)
        if len(ts) < 4: continue
        still = next((a for a, c in zip(ts, ts[1:]) if p[a] == p[c]), ts[-1])
        trans[(nearest(*p[ts[0]]), nearest(*p[still]))] += 1
same = sum(c for (a, b), c in trans.items() if a == b); tot = sum(trans.values())
print(f'   {same} of {tot} stop at the pillar nearest their spawn;', dict(trans))

print('2. wave checks:')
waves = sorted(set(s for i, s in spawn.items() if not any(k == i for b in spawn for k in splits_of(b))))
wave_ticks = sorted({s for i, s in spawn.items() if first_pos[i][0] in (17, 46) or first_pos[i][1] == 9})
print('   lane spawn ticks:', wave_ticks[:40])
def counted(T):
    c = 0
    for i, s in spawn.items():
        if s >= T: continue
        end = died.get(i, gone.get(i, (10 ** 9,))[0])
        if end > T: c += 1; continue
        if i not in hurt:  # expired: not counted from the tick it goes
            continue
        if kind[i] == 'B':
            sp = [spawn[k] for k in splits_of(i)]
            if sp and T < min(sp): c += 1
        elif T < end + 2: c += 1
    return c
gaps = list(zip(wave_ticks, wave_ticks[1:]))
ok = tot = 0
for a, b in gaps:
    for T in range(a + 4, b, 4):
        tot += 1; ok += counted(T) >= (12 if len([w for w in wave_ticks if w <= a]) < 20 else 24); print(f'   stall at t{T}: count {counted(T)}')
    tot += 1; ok += counted(b) < (12 if len([w for w in wave_ticks if w < b]) < 20 else 24)
print(f'   {ok} of {tot} checks decided as the rule says')

print('5. hitsplats on nylos:', sum(len(v) for v in hits.values()), Counter(h[2] for v in hits.values() for h in v).most_common(5))
