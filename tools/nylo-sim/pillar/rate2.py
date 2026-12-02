"""rate2.py DIR: pillar wear by nylo size, from the tob-recorder raids. Each pillar's health bar over 25-tick windows
against the small and big nylo-ticks beside it (bigs: 8345-8347, 8351-8353), least squares per party size:
% of the bar a small beside it takes a tick, and a big. Also bites (attack animations) a nylo-tick by size."""
import json, glob, sys, collections
import numpy as np
NYLO = set(range(8342, 8354)); BIG = {8345, 8346, 8347, 8351, 8352, 8353}
BITES = {8004, 7990, 8001}
W = 25
rows = collections.defaultdict(list); bites = collections.Counter(); adj = collections.Counter()
for f in sorted(glob.glob(sys.argv[1] + '/*.jsonl')):
    party = set(); win = {}; last = {}
    for l in open(f):
        if '8358' not in l: continue
        d = json.loads(l)
        if d.get('type') != 'tick': continue
        npcs = d.get('npcs', []); t = d['t']
        for p in d.get('players', []): party.add(p.get('name'))
        pil = {n['i']: n for n in npcs if n.get('id') == 8358}
        nylos = [n for n in npcs if n.get('id') in NYLO and (n.get('hp') or [1, 1])[0] != 0]
        near_by = {}
        for i, p in pil.items():
            px, pz = p['pos'][0], p['pos'][1]; s_ = b_ = 0; ids = set()
            for n in nylos:
                x, z = n['pos'][0], n['pos'][1]; sz = 2 if n['id'] in BIG else 1
                if max(max(px - (x + sz - 1), x - (px + 2), 0), max(pz - (z + sz - 1), z - (pz + 2), 0)) == 1:
                    if sz == 2: b_ += 1
                    else: s_ += 1
                    ids.add((n['i'], sz))
            near_by.update({ii: sz for ii, sz in ids})
            hp = p.get('hp')
            if not hp or hp[1] <= 0 or hp[0] < 0: continue
            r = hp[0] / hp[1] * 100
            w = win.setdefault(i, [t, r, 0, 0])
            w[2] += s_; w[3] += b_
            if t - w[0] >= W:
                rows[len(party)].append((w[1] - r, w[2], w[3])); win[i] = [t, r, 0, 0]
        for ii, sz in near_by.items(): adj[sz] += 1
        for e in d.get('ev', []):
            if e.get('e') == 'anim' and isinstance(e.get('actor'), dict) and e['actor'].get('n') in near_by and e['anim'] in BITES:
                bites[near_by[e['actor']['n']]] += 1
for n in sorted(rows):
    R = np.array([r for r in rows[n] if r[0] >= 0])
    if len(R) < 20: continue
    X = R[:, 1:]; y = R[:, 0]
    coef, *_ = np.linalg.lstsq(X, y, rcond=None)
    print(f'party {n}: {len(R)} windows, small {coef[0]:.4f}% a nylo-tick, big {coef[1]:.4f}% (big/small {coef[1] / coef[0]:.2f}); pooled {y.sum() / (X.sum()):.4f}%')
print('bites a nylo-tick beside a pillar: small', round(bites[1] / max(1, adj[1]), 3), 'big', round(bites[2] / max(1, adj[2]), 3))
