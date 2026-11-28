"""Writes scales.json: each party size's roles for the sim, from the 50 fastest Blert Nylocas rooms of that size.

  python3 -I scales.py <dir with one folder of Blert rooms per scale (1..5)> > scales.json

A player's role comes from the style of the weapons they swing in the waves (magic: Ayak, Kodai; ranged: blowpipe,
Twisted bow, chins; melee: everything melee), and, where a scale has two of a style, from the side of the room they
fire from after wave 20 (East or West). Each role's prefire tile for a wave is the median tile its players stand on
the tick that wave spawns. Trios keep the sim's existing prefires and roles; nylo hitpoints are Blert's base values.
"""
import json, os, statistics as st, sys
from collections import Counter, defaultdict

STYLE = {31113: 'G', 21006: 'G', 27275: 'G', 22323: 'G', 12904: 'G',
         12926: 'R', 28688: 'R', 20997: 'R', 11959: 'R', 26374: 'R',
         25739: 'M', 22325: 'M', 25736: 'M', 13652: 'M', 28039: 'M', 28997: 'M', 29084: 'M', 11804: 'M'}
ROLES = {1: ['S'], 2: ['G', 'R'], 3: ['G', 'R', 'M'], 4: ['G', 'R', 'M', 'F'], 5: ['GE', 'GW', 'R', 'ME', 'MW']}
STYLE_OF = {'S': 'S', 'G': 'G', 'R': 'R', 'M': 'M', 'F': 'G', 'GE': 'G', 'GW': 'G', 'ME': 'M', 'MW': 'M'}
KITS = {
    'S': ['crossbows', 'ayak', 'tbow', 'chins', 'smash', 'scythe', 'claws', 'blades'],
    'G': ['barrage', 'tome', 'crossbows', 'tbow', 'scythe', 'claws', 'tomespec'],
    'R': ['tbow', 'chins', 'crossbows', 'ayak', 'scythe', 'claws'],
    'M': ['scythe', 'smash', 'thrust', 'dinh', 'crossbows', 'ayak', 'tbow', 'blades'],
}
DUO_KITS = {'G': ['ayak', 'smash', 'crossbows', 'barrage', 'tbow', 'claws', 'blades'], 'R': KITS['R']}
FREEZE_KIT = ['barrage', 'ayak', 'smash', 'crossbows', 'claws', 'blades']
PILLAR = lambda n: 130 * (2 + 5 - n) // 2


def assign(players, n):
    """players: name -> {'style': Counter, 'x': [..]}; returns name -> role for a party of n, or None."""
    main = {p: d['style'].most_common(1)[0][0] for p, d in players.items() if d['style']}
    if len(main) != n:
        return None
    side = {p: st.mean(d['x']) if d['x'] else 32 for p, d in players.items()}
    if n == 1:
        return {p: 'S' for p in main}
    by = defaultdict(list)
    for p, s in main.items():
        by[s].append(p)
    want = Counter(STYLE_OF[r] for r in ROLES[n])
    if n == 4:
        want = Counter({'G': 2, 'R': 1, 'M': 1})
    order = {s: sorted(ps, key=lambda p: side[p]) for s, ps in by.items()}
    if any(len(order.get(s, [])) != c for s, c in want.items()):
        return None
    if n == 2:
        return {order['G'][0]: 'G', order['R'][0]: 'R'}
    if n == 3:
        return {order['G'][0]: 'G', order['R'][0]: 'R', order['M'][0]: 'M'}
    if n == 4:
        west, east = order['G']
        return {west: 'G', east: 'F', order['R'][0]: 'R', order['M'][0]: 'M'}
    return {order['G'][0]: 'GW', order['G'][1]: 'GE', order['R'][0]: 'R', order['M'][0]: 'MW', order['M'][1]: 'ME'}


def scale(d, n):
    tiles = defaultdict(lambda: defaultdict(list))
    hp = defaultdict(Counter)
    used = 0
    for f in sorted(os.listdir(d)):
        if f == 'index.json':
            continue
        ev = json.load(open(os.path.join(d, f)))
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
            elif e['type'] == 7 and 'nylo' in e.get('npc', {}):
                hp['big' if e['npc']['nylo']['big'] else 'small'][e['npc']['hitpoints'] & 0xffff] += 1
        roles = assign(players, n)
        if not roles:
            continue
        used += 1
        at = defaultdict(dict)
        for e in ev:
            if e['type'] == 4 and e['player']['name'] in roles:
                at[e['tick']][roles[e['player']['name']]] = (e['xCoord'] - 3264, e['yCoord'] - 4224)
        for w, t in waves.items():
            for r, xz in at.get(t, {}).items():
                tiles[r][w].append(xz)
    prefires = []
    for w in range(1, 32):
        row = []
        for r in ROLES[n]:
            pts = tiles[r].get(w) or tiles[r].get(w - 1) or [(32, 24)]
            row.append([int(st.median(x for x, _ in pts)), int(st.median(z for _, z in pts))])
        prefires.append(row)
    kits = {r: (DUO_KITS[r] if n == 2 else FREEZE_KIT if r == 'F' else KITS[STYLE_OF[r]]) for r in ROLES[n]}
    return {'roles': [{'key': r, 'style': STYLE_OF[r], 'kit': kits[r]} for r in ROLES[n]], 'prefires': prefires,
            'smallHp': hp['small'].most_common(1)[0][0], 'bigHp': hp['big'].most_common(1)[0][0], 'pillarHp': PILLAR(n),
            'rooms': used}


out = {}
for n in (1, 2, 3, 4, 5):
    d = os.path.join(sys.argv[1], str(n))
    if os.path.isdir(d):
        out[n] = scale(d, n)
        print(f'scale {n}: roles from {out[n]["rooms"]} rooms', file=sys.stderr)
out[3]['prefires'] = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'prefires.json')))
json.dump(out, sys.stdout, separators=(',', ':'))
