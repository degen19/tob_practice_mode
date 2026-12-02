"""perbite.py DIR HP_SOLO: per-bite damage from the recorder's solo rooms (pillar hitpoints known: Jagex's 330).
Windows of 30 ticks per pillar: bites k (animations of nylos beside it) and hitpoints lost (bar drop x 330/100).
Mean a bite = sum lost / sum k; variance a bite from the spread of (lost - k*mean) against k, less the bar's rounding."""
import json, glob, sys, collections
import numpy as np
NYLO = set(range(8342, 8354)); BIG = {8345, 8346, 8347, 8351, 8352, 8353}; BITES = {8004, 7990, 8001}
H = float(sys.argv[2]); W = 30
def gap(x, z, s, p): return max(max(p[0] - (x + s - 1), x - (p[0] + 2), 0), max(p[1] - (z + s - 1), z - (p[1] + 2), 0))
rows = []
for f in sorted(glob.glob(sys.argv[1] + '/*.jsonl')):
    party = set(); win = {}
    for l in open(f):
        if '8358' not in l: continue
        d = json.loads(l)
        if d.get('type') != 'tick': continue
        npcs = d.get('npcs', []); t = d['t']
        for p in d.get('players', []): party.add(p.get('name'))
        pil = {n['i']: n for n in npcs if n.get('id') == 8358}
        owner = {}
        for n in npcs:
            if n.get('id') not in NYLO: continue
            s = 2 if n['id'] in BIG else 1
            for i, p in pil.items():
                if gap(n['pos'][0], n['pos'][1], s, p['pos']) == 1: owner[n['i']] = i
        bites = collections.Counter(owner[e['actor']['n']] for e in d.get('ev', []) if e.get('e') == 'anim' and isinstance(e.get('actor'), dict) and e['actor'].get('n') in owner and e['anim'] in BITES)
        for i, p in pil.items():
            hp = p.get('hp')
            if not hp or hp[1] <= 0 or hp[0] <= 0: win.pop(i, None); continue
            w = win.setdefault(i, [t, hp[0], 0])
            w[2] += bites[i]
            if t - w[0] >= W:
                if len(party) == 1: rows.append((w[2], (w[1] - hp[0]) * H / 100))
                win[i] = [t, hp[0], 0]
R = np.array([r for r in rows if r[1] >= 0 and r[0] > 0])
k, L = R[:, 0], R[:, 1]
m = L.sum() / k.sum()
res = L - k * m
# Var(res) = k*v + q, q = rounding of two bar readings: (H/100)^2/6
A = np.vstack([k, np.ones_like(k)]).T
coef, *_ = np.linalg.lstsq(A, res ** 2, rcond=None)
print(f'{len(R)} solo windows, {int(k.sum())} bites: mean {m:.3f} hp a bite, variance a bite {coef[0]:.3f} (0-2 even: 0.667; always 1: 0), rounding term {coef[1]:.2f} (expect {(H / 100) ** 2 / 6:.2f})')
