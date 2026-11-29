"""blert_trends.py <scale> [first=6]: (from blert_seq.py) every wave 1-31, wave 31 with up to 12 attacks (the cleanup). Blert's late-wave sequences. For each seat and wave 20-31, the first attacks it makes
after the wave spawns: what it hits (wNN lane slot B|s colour, 'split', or an older nylo), with what, how many ticks
into the wave, and whether the rooms making the commonest choice are faster than the rest."""
import json, os, sys, statistics as st
from collections import Counter, defaultdict
_src = open('/home/claude/tob_practice_mode/tools/nylo-sim/scales.py').read()
_defs = {}
exec(_src[:_src.index('def scale(')], _defs)
assign, STYLE, ROLES = _defs['assign'], _defs['STYLE'], _defs['ROLES']

N = int(sys.argv[1]); FIRST = int(sys.argv[2]) if len(sys.argv) > 2 else 6
LAST_FIRST = 12
D = f'/home/claude/blertdata/nylo/{N}'
LANE = {1: 'W', 2: 'S', 3: 'E', 0: 'split'}
COL = {0: 'M', 1: 'R', 2: 'G'}
OBJ = json.load(open('/home/claude/work/objnames.json'))
SHORT = {'toxic_blowpipe': 'bp', 'eye_of_ayak': 'ayak', 'twisted_bow': 'tbow', 'chinchompa': 'chin', 'ascension_crossbows': 'xbow',
         'scythe_of_vitur': 'scythe', 'sulphur_blades': 'blades', 'dragon_claws': 'claws', 'bh_dragon_claws': 'claws',
         'tumekens_shadow': 'shadow', 'ancient_sceptre': 'barrage', 'dinhs_bulwark': 'dinh', 'zoryas_tome': 'tome',
         'glacial_temotli': 'temotli', 'obligator': 'obligator', 'kodai_wand': 'barrage', 'nightmare_staff': 'barrage'}


def wname(w):
    n = OBJ.get(str(w), str(w))
    return next((v for k, v in SHORT.items() if n.startswith(k)), n)


seq = defaultdict(lambda: defaultdict(list))
for f in sorted(os.listdir(D)):
    if f == 'index.json':
        continue
    ev = json.load(open(os.path.join(D, f)))
    if not isinstance(ev, list):
        continue
    boss = next((e['tick'] for e in ev if e['type'] == 123), None)
    if boss is None:
        continue
    waves = {e['nyloWave']['wave']: e['tick'] for e in ev if e['type'] == 120}
    players = defaultdict(lambda: {'style': Counter(), 'x': []})
    for e in ev:
        if e['type'] == 5 and e['tick'] < boss:
            s = STYLE.get((e['attack'].get('weapon') or {}).get('id'))
            p = players[e['player']['name']]
            if s:
                p['style'][s] += 1
            if e['tick'] >= waves.get(20, 1e9):
                p['x'].append(e['xCoord'] - 3264)
    roles = assign(players, N)
    if not roles:
        continue
    info = {}
    lanes = defaultdict(list)
    for e in ev:
        if e['type'] == 7 and 'nylo' in e.get('npc', {}):
            ny = e['npc']['nylo']; x, y = e['xCoord'] - 3264, e['yCoord'] - 4224
            info[e['npc']['roomId']] = dict(wave=ny['wave'], lane=LANE.get(ny['spawnType'], '?'), big=ny['big'], col=COL.get(ny['style'], '?'), x=x, y=y)
            if ny['spawnType'] in (1, 2, 3):
                lanes[(ny['wave'], ny['spawnType'])].append((x, y, e['npc']['roomId']))
    for (w, lt), ns in lanes.items():
        for x, y, rid in ns:
            if lt == 2:
                slot = 'w' if x <= min(a for a, _, _ in ns) and len({a for a, _, _ in ns}) > 1 else ('e' if len({a for a, _, _ in ns}) > 1 else '')
            else:
                slot = 'n' if y >= max(b for _, b, _ in ns) and len({b for _, b, _ in ns}) > 1 else ('s' if len({b for _, b, _ in ns}) > 1 else '')
            info[rid]['slot'] = slot
    by = defaultdict(list)
    for e in ev:
        if e['type'] == 5 and e['player']['name'] in roles and e['tick'] < boss:
            by[roles[e['player']['name']]].append(e)
    for r, atk in by.items():
        for w in range(1, 32):
            t0 = waves.get(w)
            if t0 is None:
                continue
            t1 = waves.get(w + 1, boss) - 2 if w < 31 else boss
            first = [e for e in atk if t0 - 2 <= e['tick'] < t1][:LAST_FIRST if w == 31 else FIRST]
            row = []
            for e in first:
                tg = info.get((e['attack'].get('target') or {}).get('roomId'))
                if not tg:
                    what = '?'
                elif tg['lane'] == 'split':
                    what = 'split' + tg['col']
                else:
                    age = w - tg['wave']
                    what = f"w{tg['wave']}{tg['lane']}{tg.get('slot', '')}{'B' if tg['big'] else 's'}{tg['col']}" if age <= 0 else f"old{tg['lane']}{'B' if tg['big'] else 's'}{tg['col']}(-{age})"
                row.append(f"{what}:{wname((e['attack'].get('weapon') or {}).get('id'))}@{e['tick'] - t0:+d}#{e['xCoord'] - 3264},{e['yCoord'] - 4224}")
            seq[(r, w)][len(seq[(r, w)])].append((boss, row))

if os.environ.get('SEQ_JSON'):
    json.dump({r: {str(w): [row for _, row in [v[0] for v in seq[(r, w)].values()]] for w in range(1, 32) if seq[(r, w)]} for r in ROLES[N]}, open(os.environ['SEQ_JSON'], 'w'))
print(f'scale {N}: first {FIRST} attacks after each wave from 20, by seat')
for r in ROLES[N]:
    print(f'\n== {r}')
    for w in range(1, 32):
        rooms = [v[0] for v in seq[(r, w)].values()]
        if not rooms:
            continue
        lines = []
        for k in range(LAST_FIRST if w == 31 else FIRST):
            c = Counter(row[k].split('@')[0] for _, row in rooms if len(row) > k)
            if not c:
                break
            top, n = c.most_common(1)[0]
            ticks = [int(row[k].split('@')[1]) for _, row in rooms if len(row) > k and row[k].split('@')[0] == top]
            with_ = [b for b, row in rooms if len(row) > k and row[k].split('@')[0] == top]
            without = [b for b, row in rooms if not (len(row) > k and row[k].split('@')[0] == top)]
            gain = (st.mean(without) - st.mean(with_)) if without and with_ else 0
            lines.append(f"{top}@{st.median(ticks):+.0f} {100 * n // len(rooms)}%{' faster %.1f' % gain if without else ''}")
        print(f'  w{w}: ' + ' | '.join(lines))
