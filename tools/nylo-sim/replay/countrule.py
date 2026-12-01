"""countrule.py: which counting rule reproduces Blert's own nylosAlive at every wave check (stall events, 121), from
the HP of every nylo. Candidates vary how long a killed small and a killed big keep counting."""
import json, glob, collections, itertools
IDS = set(range(8342, 8354))
rooms = []
for f in glob.glob('/home/claude/blertdata/replay/*/*/*.json'):
    ev = json.load(open(f))
    hp = collections.defaultdict(dict); big = {}; born = {}; kids = collections.defaultdict(list)
    for e in ev:
        if e.get('type') in (7, 8) and e['npc']['id'] in IDS:
            r = e['npc']['roomId']; hp[r][e['tick']] = e['npc']['hitpoints'] >> 16
            big[r] = e['npc']['id'] in (8345, 8346, 8347, 8351, 8352, 8353); born.setdefault(r, e['tick'])
            ny = e['npc'].get('nylo') or {}
            if e.get('type') == 7 and ny.get('parentRoomId'): kids[ny['parentRoomId']].append(e['tick'])
        if e.get('type') == 9 and e['npc']['roomId'] in hp: hp[e['npc']['roomId']][e['tick']] = 0
    death = {}
    for r, h in hp.items():
        z = [t for t, v in sorted(h.items()) if v == 0]
        if z: death[r] = z[0]
    checks = [(e['tick'], e['nyloWave']['nylosAlive']) for e in ev if e.get('type') == 121]
    rooms.append((born, death, big, kids, checks))
def count(room, T, small_dying, big_rule, expired_rule='none'):
    born, death, big, kids, _ = room
    c = 0
    for r, b in born.items():
        if b > T: continue
        d = death.get(r)
        if d is None or d > T: c += 1; continue
        if big[r]:
            split = min(kids.get(r, [d + 7]))
            if big_rule == 'split' and T < split: c += 1
            elif isinstance(big_rule, int) and T < d + big_rule: c += 1
        elif d - b >= 52 and expired_rule == 'none': pass
        elif T < d + small_dying: c += 1
    return c
best = []
for sd, br in itertools.product(range(1, 4), ['split']):
    ok = tot = 0; diff = collections.Counter()
    for room in rooms:
        for T, n in room[4]:
            m = count(room, T, sd, br); tot += 1; ok += (m == n); diff[m - n] += 1
    best.append((ok / tot, sd, br, dict(diff.most_common(4))))
for b in sorted(best, reverse=True)[:6]: print(f'{b[0]:.3f} small counts {b[1]} ticks after death, big {b[2]}: off by {b[3]}')
