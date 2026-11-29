"""seats.py: per scale and seat, Blert's lane hits a room and their weapons, vs the live bots' (from /tmp/lane<n>.log)."""
import json, os, sys
from collections import Counter, defaultdict
_src = open('/home/claude/tob_practice_mode/tools/nylo-sim/scales.py').read()
_defs = {}
exec(_src[:_src.index('def scale(')], _defs)
assign, STYLE = _defs['assign'], _defs['STYLE']
exec(open('/home/claude/work/chins/chins.py').read().split('def files')[0])
in_lane = lambda x, y: (y in (24, 25) and (x < 26 or x > 37)) or (x in (31, 32) and y < 19)
for s in (2, 3, 4, 5):
    d = f'/home/claude/blertdata/nylo/{s}'
    lane, allw, rooms = defaultdict(Counter), defaultdict(Counter), 0
    for f in os.listdir(d):
        if f == 'index.json': continue
        ev = json.load(open(os.path.join(d, f)))
        if not isinstance(ev, list): continue
        boss = next((e['tick'] for e in ev if e['type'] == 123), 1e9)
        w20 = next((e['tick'] for e in ev if e['type'] == 120 and e['nyloWave']['wave'] == 20), 1e9)
        players = defaultdict(lambda: {'style': Counter(), 'x': []})
        for e in ev:
            if e['type'] == 5 and e['tick'] < boss:
                st = STYLE.get((e['attack'].get('weapon') or {}).get('id'))
                p = players[e['player']['name']]
                if st: p['style'][st] += 1
                if e['tick'] >= w20: p['x'].append(e['xCoord'] - 3264)
        roles = assign(players, s)
        if not roles: continue
        rooms += 1
        pos = {}
        for e in ev:
            n = e.get('npc')
            if n and e['type'] in (7, 8): pos[(n['roomId'], e['tick'])] = (e['xCoord'] - 3264, e['yCoord'] - 4224)
        for e in ev:
            if e['type'] != 5 or e['player']['name'] not in roles: continue
            seat = roles[e['player']['name']]
            w = name((e['attack'].get('weapon') or {}).get('id'))
            allw[seat][w] += 1
            p = pos.get(((e['attack'].get('target') or {}).get('roomId'), e['tick']))
            if p and in_lane(*p): lane[seat][w] += 1
    bots, brooms = defaultdict(Counter), set()
    for l in open(f'/tmp/lane{s}.log', errors='ignore'):
        if l.startswith('nylolane '):
            f = l.split(); brooms.add(f[1])
            if in_lane(int(f[4]), int(f[5])): bots[f[2]][f[3]] += 1
    print(f'\n## {s}s ({rooms} Blert rooms, {len(brooms)} bot rooms): lane hits a room, weapons')
    for seat in sorted(set(lane) | set(bots)):
        b, o = lane[seat], bots[seat]
        fmt = lambda c, n: ', '.join(f'{k} {v / n:.1f}' for k, v in c.most_common(4))
        print(f'  {seat:>2}: Blert {sum(b.values()) / max(rooms, 1):5.1f} ({fmt(b, max(rooms, 1))}) | bots {sum(o.values()) / max(len(brooms), 1):5.1f} ({fmt(o, max(len(brooms), 1))})')
