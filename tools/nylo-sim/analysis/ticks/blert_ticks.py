"""blert_ticks.py <scale>: per seat, damage ticks (each attack's weapon cooldown summed) and ticks lost (room length
from 2 ticks before wave 1 to the room's last attack, minus damage ticks) in Blert's rooms. Cooldowns: each weapon's commonest gap
between back-to-back attacks with it."""
import json, os, sys, statistics as st
from collections import Counter, defaultdict
_src = open('/home/claude/tob_practice_mode/tools/nylo-sim/scales.py').read(); _d = {}
exec(_src[:_src.index('def scale(')], _d)
assign, STYLE = _d['assign'], _d['STYLE']
exec(open('/home/claude/work/chins/chins.py').read().split('def files')[0])
n = int(sys.argv[1]); d = f'/home/claude/blertdata/nylo/{n}'
rooms = []
gaps = defaultdict(Counter)
for f in os.listdir(d):
    if f == 'index.json': continue
    ev = json.load(open(os.path.join(d, f)))
    if not isinstance(ev, list): continue
    boss = next((e['tick'] for e in ev if e['type'] == 123), None)
    w1 = next((e['tick'] for e in ev if e['type'] == 120 and e['nyloWave']['wave'] == 1), None)
    if boss is None or w1 is None: continue
    atk = [e for e in ev if e['type'] == 5 and w1 - 2 <= e['tick'] < boss]
    players = defaultdict(lambda: {'style': Counter(), 'x': []})
    for e in atk:
        s = STYLE.get((e['attack'].get('weapon') or {}).get('id'))
        if s: players[e['player']['name']]['style'][s] += 1
    roles = assign(players, n) if n > 1 else {p: 'S' for p in players}
    if not roles: continue
    by = defaultdict(list)
    for e in atk: by[e['player']['name']].append((e['tick'], name((e['attack'].get('weapon') or {}).get('id'))))
    for p, a in by.items():
        for (t0, w0), (t1, w1_) in zip(a, a[1:]):
            if w0 == w1_ and t1 - t0 <= 7: gaps[w0][t1 - t0] += 1
    last = max(t for a in by.values() for t, _ in a)
    rooms.append((last - (w1 - 2), {roles[p]: a for p, a in by.items() if p in roles}))
SPEED = {w: c.most_common(1)[0][0] for w, c in gaps.items() if sum(c.values()) >= 20}
print(f'## {n}s: {len(rooms)} rooms, mean length {st.mean(L for L, _ in rooms):.1f}; cooldowns: ' + ', '.join(f'{w} {s}' for w, s in sorted(SPEED.items(), key=lambda x: -sum(gaps[x[0]].values()))[:12]))
per = defaultdict(lambda: [[], []])
for L, seats in rooms:
    for seat, a in seats.items():
        dmg = sum(SPEED.get(w, 4) for _, w in a)
        per[seat][0].append(dmg); per[seat][1].append(L - dmg)
for seat, (dm, lost) in sorted(per.items()):
    print(f'  {seat:>2}: damage ticks {st.mean(dm):6.1f} | ticks lost {st.mean(lost):5.1f} ({st.mean(lost) / (st.mean(dm) + st.mean(lost)):.0%})')
json.dump(SPEED, open(f'/home/claude/work/ticks/speeds{n}.json', 'w'))
