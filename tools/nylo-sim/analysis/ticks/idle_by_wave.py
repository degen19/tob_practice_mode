"""idle_by_wave.py <seat> <scale>: ticks a seat loses by stretch of the room (waves 1-10, 11-20, 21-31, after 31): Blert vs
the bots' trace /tmp/tk<scale>.log. A tick is lost when no weapon cooldown of the seat covers it."""
import json, os, sys, statistics as st, subprocess
from collections import defaultdict, Counter
seat, n = sys.argv[1], int(sys.argv[2])
_src = open('/home/claude/tob_practice_mode/tools/nylo-sim/scales.py').read(); _d = {}
exec(_src[:_src.index('def scale(')], _d)
assign, STYLE = _d['assign'], _d['STYLE']
exec(open('/home/claude/work/chins/chins.py').read().split('def files')[0])
BS = json.load(open(f'/home/claude/work/ticks/speeds{n}.json'))
SIM = json.loads(subprocess.check_output(['node', '-e', "const {WEAPONS}=require('/home/claude/tob_practice_mode/tools/nylo-sim/sim');console.log(JSON.stringify(Object.fromEntries(Object.entries(WEAPONS).map(([k,v])=>[k,v.speed]))))"]))
STRETCH = [(1, 10), (11, 20), (21, 31), (32, 99)]
def lost(attacks, spd, waves, last):
    cover = set()
    for t, w in attacks:
        cover.update(range(t, t + spd.get(w, 4)))
    out = Counter()
    for t in range(waves[1] - 2, last + 1):
        if t in cover: continue
        wv = max((k for k, wt in waves.items() if wt - 2 <= t), default=1)
        out[next(i for i, (a, b) in enumerate(STRETCH) if a <= (wv if t < waves.get(31, 9e9) + 8 else 32) <= b)] += 1
    return out
blert = []
d = f'/home/claude/blertdata/nylo/{n}'
for f in os.listdir(d):
    if f == 'index.json': continue
    ev = json.load(open(os.path.join(d, f)))
    if not isinstance(ev, list): continue
    waves = {e['nyloWave']['wave']: e['tick'] for e in ev if e['type'] == 120}
    if 1 not in waves: continue
    atk = [e for e in ev if e['type'] == 5 and e['tick'] >= waves[1] - 2]
    players = defaultdict(lambda: {'style': Counter(), 'x': []})
    for e in atk:
        s = STYLE.get((e['attack'].get('weapon') or {}).get('id'))
        if s: players[e['player']['name']]['style'][s] += 1
    roles = assign(players, n)
    if not roles: continue
    last = max(e['tick'] for e in atk)
    mine = [(e['tick'], name((e['attack'].get('weapon') or {}).get('id'))) for e in atk if roles.get(e['player']['name']) == seat]
    blert.append(lost(mine, BS, waves, last))
bots = []
by = defaultdict(lambda: defaultdict(list))
for l in open(f'/tmp/tk{n}.log', errors='ignore'):
    if l.startswith('nylolane '):
        f = l.split(); by[f[1]][f[2]].append((int(f[6]), f[3]))
WAVES = None
for room, seats in by.items():
    last = max(t for a in seats.values() for t, _ in a)
    waves = {k: 4 + 4 * (k - 1) for k in range(1, 32)}
    bots.append(lost(seats.get(seat, []), SIM, waves, last))
names = ['waves 1-10', '11-20', '21-31', 'cleanup']
for label, rs in (('Blert', blert), ('bots', bots)):
    print(f'{label:>5} {seat} {n}s: ' + ' | '.join(f'{names[i]} {st.mean(r[i] for r in rs):.1f}' for i in range(4)))
