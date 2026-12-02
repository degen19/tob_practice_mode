"""rate_ours.py GLOB: the same measure on the server's own recordings (Blert-format type 8 updates carry the pillars' hp)."""
import json, glob, sys, collections
NYLO = set(range(8342, 8354)); BIG = {8345, 8346, 8347, 8351, 8352, 8353}
pct = nt = 0.0; rooms = 0; hpmax = collections.Counter()
for f in glob.glob(sys.argv[1]):
    by_t = collections.defaultdict(list)
    for l in open(f):
        if '"type":8' not in l: continue
        e = json.loads(l)
        by_t[e['tick']].append(e)
    prev = {}; rooms += 1
    for t in sorted(by_t):
        es = by_t[t]
        pil = [e for e in es if e['npc']['id'] == 8358]
        ny = [e for e in es if e['npc']['id'] in NYLO and (e['npc']['hitpoints'] >> 16) > 0]
        for p in pil:
            cur, mx = p['npc']['hitpoints'] >> 16, p['npc']['hitpoints'] & 0xffff
            if mx <= 0: continue
            hpmax[mx] += 1
            px, pz = p['xCoord'], p['yCoord']; k = (px, pz)
            near = 0
            for n in ny:
                x, z = n['xCoord'], n['yCoord']; s = 2 if n['npc']['id'] in BIG else 1
                if max(max(px - (x + s - 1), x - (px + 2), 0), max(pz - (z + s - 1), z - (pz + 2), 0)) == 1: near += 1
            r = cur / mx
            if k in prev:
                pct += max(0, prev[k] - r) * 100; nt += near
            prev[k] = r
print(f'{rooms} rooms, pillar max hp {hpmax.most_common(2)}: {pct / nt:.4f}% a nylo-tick, {4 * pct / nt:.3f}% a bite')
