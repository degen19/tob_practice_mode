"""rate.py DIR: pillar health lost per biting nylo, from the tob-recorder raids. For each Nylocas room: each pillar's
health bar (hp ratio/scale) every tick, and the live nylos standing beside it (footprint 1 tile from the 3x3).
Prints, by party size, % of a pillar's bar lost per nylo-tick beside it, and per bite if bites come every 4 ticks."""
import json, glob, sys, collections
NYLO = set(range(8342, 8358))
res = collections.defaultdict(lambda: [0.0, 0])
rooms = collections.Counter()
for f in sorted(glob.glob(sys.argv[1] + '/*.jsonl')):
    hp_prev = {}; party = set(); seen = False; adj = collections.Counter(); lost = collections.Counter()
    for l in open(f):
        if '"tick"' not in l[:30] and '"type": "tick"' not in l[:40]: continue
        if '8358' not in l: continue
        d = json.loads(l)
        if d.get('type') != 'tick': continue
        npcs = d.get('npcs', [])
        pillars = {n['i']: n for n in npcs if n.get('id') == 8358}
        if not pillars: continue
        seen = True
        for p in d.get('players', []): party.add(p.get('name'))
        nylos = [n for n in npcs if n.get('id') in NYLO]
        for i, p in pillars.items():
            hp = p.get('hp')
            if not hp or hp[1] <= 0 or hp[0] < 0: continue
            px, pz = p['pos'][0], p['pos'][1]
            near = 0
            for n in nylos:
                x, z = n['pos'][0], n['pos'][1]; s = 2 if n['id'] in range(8348, 8354) or n['id'] in (8355, 8356, 8357) and False else 1
                g = max(max(px - (x + s - 1), x - (px + 2), 0), max(pz - (z + s - 1), z - (pz + 2), 0))
                if g == 1: near += 1
            r = hp[0] / hp[1]
            if i in hp_prev:
                lost[len(party)] += max(0.0, hp_prev[i] - r) * 100
                adj[len(party)] += near
            hp_prev[i] = r
    if seen:
        n = len(party); rooms[n] += 1
        res[n][0] += lost[n]; res[n][1] += adj[n]
for n in sorted(res):
    pct, nt = res[n]
    print(f'party {n}: {rooms[n]} rooms, {pct:.0f}% lost over {nt} nylo-ticks beside a pillar -> {pct / max(1, nt):.4f}% a nylo-tick, {4 * pct / max(1, nt):.3f}% a bite')
