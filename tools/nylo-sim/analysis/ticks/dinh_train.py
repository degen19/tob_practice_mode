"""dinh_train.py OUT.tsv SIZE:GLOB...: a row per tick for each Blert player who swings a Dinh's in that room, whenever a
melee nylo is within reach - the bash around them (melee bigs and smalls within 5, fresh and old), the room (live count,
cap, the 4-tick check cycle, the wave), and y=1 on the tick they swung it."""
import json, glob, sys, gzip
from collections import defaultdict

DINH = 21015
IDS = {8342: (0, 0, 0), 8343: (1, 0, 0), 8344: (2, 0, 0), 8345: (0, 1, 0), 8346: (1, 1, 0), 8347: (2, 1, 0),
       8348: (0, 0, 1), 8349: (1, 0, 1), 8350: (2, 0, 1), 8351: (0, 1, 1), 8352: (1, 1, 1), 8353: (2, 1, 1)}
FRESH = 24
REACH = 2
KEYS = ['size', 'room', 'player', 'tick', 'y', 'bigs', 'freshBigs', 'smalls', 'freshSmalls', 'bigAdj', 'adj', 'minBigAge',
        'meleeHp', 'others', 'alive', 'over', 'cycle', 'cleanup', 'wave']


def dist(px, py, x, y, size):
    dx = 0 if x <= px <= x + size - 1 else min(abs(px - x), abs(px - (x + size - 1)))
    dy = 0 if y <= py <= y + size - 1 else min(abs(py - y), abs(py - (y + size - 1)))
    return max(dx, dy)


def room(size, path):
    ev = json.load(gzip.open(path, 'rt') if path.endswith('.gz') else open(path))
    by = defaultdict(list)
    for e in ev:
        if 'tick' in e:
            by[e['tick']].append(e)
    specs = defaultdict(set)
    for e in ev:
        if e.get('type') == 5 and (e['attack'].get('weapon') or {}).get('id') == DINH and e['attack'].get('type') == 24:
            specs[e['player']['name']].add(e['tick'])
    if not specs or not by:
        return []
    boss = min((e['tick'] for e in ev if e.get('type') in (7, 8) and 8354 <= e['npc']['id'] <= 8357), default=max(by) + 1)
    wave, waveAt, cap, born, ppos, prev, out = 0, 0, 12, {}, {}, {}, []
    for t in range(0, boss):
        cur = {}
        for e in by.get(t, []):
            ty = e.get('type')
            if ty == 120:
                wave, waveAt, cap = e['nyloWave']['wave'], t, e['nyloWave'].get('roomCap', cap)
            elif ty == 4:
                ppos[e['player']['name']] = (e['xCoord'], e['yCoord'])
            elif ty in (7, 8) and e['npc']['id'] in IDS:
                rid = e['npc']['roomId']
                born.setdefault(rid, t)
                hp = e['npc']['hitpoints'] >> 16
                if hp > 0:
                    cur[rid] = (e['xCoord'], e['yCoord'], *IDS[e['npc']['id']], hp)
        state = prev
        for name, ticks in specs.items():
            if name not in ppos or not state:
                continue
            if any(0 < s - t <= 3 for s in ticks):
                continue
            px, py = ppos[name]
            mel = [(r, v) for r, v in state.items() if v[2] == 0 and dist(px, py, v[0], v[1], 2 if v[3] else 1) <= 5]
            adj = [(r, v) for r, v in mel if dist(px, py, v[0], v[1], 2 if v[3] else 1) <= REACH]
            if not adj:
                continue
            bigs = [(r, v) for r, v in mel if v[3]]
            smalls = [(r, v) for r, v in mel if not v[3]]
            age = lambda r: t - born[r]
            out.append(dict(size=size, room=path.split('/')[-1][:8], player=name, tick=t, y=1 if t in ticks else 0,
                            bigs=len(bigs), freshBigs=sum(1 for r, _ in bigs if age(r) <= FRESH), smalls=len(smalls),
                            freshSmalls=sum(1 for r, _ in smalls if age(r) <= FRESH), bigAdj=sum(1 for r, v in adj if v[3]),
                            adj=len(adj), minBigAge=min((age(r) for r, _ in bigs), default=99),
                            meleeHp=sum(v[5] for _, v in mel), others=len(state) - len(mel), alive=len(state),
                            over=len(state) - cap, cycle=(t - waveAt) % 4 if wave < 31 else 4, cleanup=1 if wave >= 31 else 0, wave=wave))
        prev = cur
    return out


rows = []
for arg in sys.argv[2:]:
    size, pat = arg.split(':', 1)
    for p in sorted(glob.glob(pat)):
        rows += room(int(size), p)
with open(sys.argv[1], 'w') as f:
    f.write('\t'.join(KEYS) + '\n')
    for r in rows:
        f.write('\t'.join(str(r[k]) for k in KEYS) + '\n')
print(len(rows), 'rows', sum(r['y'] for r in rows), 'specs')
