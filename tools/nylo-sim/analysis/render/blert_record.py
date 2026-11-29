"""python3 -I blert_record.py <out.json> <label>=<stage-12 events.json>...: Blert Nylocas rooms tick by tick for the viewer,
in the sim's room-local tiles (real - 3264, real - 4224), up to Vasilias' drop-in."""
import json, os, sys
from collections import defaultdict

IDS = {8342: (0, 0, 0), 8343: (1, 0, 0), 8344: (2, 0, 0), 8345: (0, 1, 0), 8346: (1, 1, 0), 8347: (2, 1, 0),
       8348: (0, 0, 1), 8349: (1, 0, 1), 8350: (2, 0, 1), 8351: (0, 1, 1), 8352: (1, 1, 1), 8353: (2, 1, 1)}
WEAPON_STYLE = {31113: 'magic', 12926: 'ranged', 28688: 'ranged', 20997: 'ranged', 11959: 'ranged', 26374: 'ranged',
                25739: 'melee', 22325: 'melee', 25736: 'melee', 13652: 'melee', 28039: 'melee', 28997: 'melee',
                29084: 'melee', 11804: 'melee', 21006: 'magic'}
WEAPON_NAME = {31113: 'ayak', 12926: 'blowpipe', 28688: 'blowpipe', 20997: 'tbow', 11959: 'chins', 26374: 'zcb',
               25739: 'scythe', 22325: 'scythe', 25736: 'scythe', 13652: 'claws', 28039: 'claws', 28997: 'macuahuitl',
               29084: 'sulphur blades', 11804: 'bgs', 21006: 'kodai'}


OBJ = json.load(open('/home/claude/work/objnames.json'))
SHORT = {'eye_of_ayak': 'ayak', 'toxic_blowpipe_loaded': 'blowpipe', 'twisted_bow': 'tbow', 'chinchompa_black': 'chins',
         'ascension_crossbows': 'crossbows', 'obligator': 'obligator', 'sulphur_blades': 'sulphur blades',
         'dinhs_bulwark': 'dinh', 'zoryas_tome': 'tome', 'ancient_sceptre': 'barrage', 'scythe_of_vitur': 'scythe',
         'dragon_claws': 'claws', 'tumekens_shadow': 'shadow'}


def weapon(w):
    if w in WEAPON_NAME:
        return WEAPON_NAME[w]
    n = OBJ.get(str(w), str(w))
    return next((v for k, v in SHORT.items() if n.startswith(k)), n)


def load(path):
    if path.endswith('.jsonl'):
        return [json.loads(l) for l in open(path) if l.strip()]
    return json.load(open(path))


def record(path, name):
    ev = load(path)
    for e in ev:
        if e['type'] == 1000:
            h = e['hit']
            e.update(type=5, player={'name': h['player']}, attack={'weapon': {'id': h['weapon']}, 'target': {'roomId': h['roomId']}})
    boss = next((e['tick'] for e in ev if e['type'] == 123), None)
    end = boss if boss is not None else max(e['tick'] for e in ev)
    by = defaultdict(list)
    for e in ev:
        by[e['tick']].append(e)
    names, roles = [], {}
    per = defaultdict(lambda: defaultdict(int))
    for e in ev:
        if e['type'] == 5 and e['tick'] < end:
            per[e['player']['name']][(e['attack'].get('weapon') or {}).get('id')] += 1
        if e['type'] == 4 and e['player']['name'] not in names:
            names.append(e['player']['name'])
    order = names
    roles = [next((r for r in ('mage', 'ranger', 'melee', 'freeze') if p.lower().startswith(r)), None) or weapon(max(per[p], key=per[p].get)) if per[p] else '-' for p in order]
    nylo_ids, wave, alive_cap = set(), 0, (0, 12)
    pos = {p: (0, 0) for p in order}
    frames = []
    for t in range(0, end + 1):
        nylos, attacks = [], []
        for e in by.get(t, []):
            if e['type'] == 120:
                wave = e['nyloWave']['wave']
                alive_cap = (e['nyloWave']['nylosAlive'], e['nyloWave']['roomCap'])
            elif e['type'] == 4 and e['player']['name'] in pos:
                pos[e['player']['name']] = (e['xCoord'] - 3264, e['yCoord'] - 4224)
            elif e['type'] in (7, 8) and e['npc']['id'] in IDS:
                s, big, fighting = IDS[e['npc']['id']]
                cur, base = e['npc']['hitpoints'] >> 16, e['npc']['hitpoints'] & 0xffff
                nylos.append([e['npc']['roomId'], e['xCoord'] - 3264, e['yCoord'] - 4224, 2 if big else 1, s, cur, base,
                              (1 if fighting else 0) | (2 if cur <= 0 else 0)])
            elif e['type'] == 5 and e['player']['name'] in order:
                w = (e['attack'].get('weapon') or {}).get('id')
                attacks.append([order.index(e['player']['name']), (e['attack'].get('target') or {}).get('roomId'),
                                weapon(w)])
        frames.append({'t': t, 'w': wave, 'c': alive_cap[0], 'cap': alive_cap[1], 'n': nylos,
                       'p': [list(pos[p]) for p in order], 'a': attacks})
    return {'name': name, 'source': 'blert', 'scale': len(order), 'boss': boss, 'roles': roles, 'frames': frames}


out = sys.argv[1]
rooms = [record(p, label) for label, p in (a.split('=', 1) for a in sys.argv[2:])]
json.dump(rooms, open(out, 'w'), separators=(',', ':'))
for r in rooms:
    print(r['name'], 'scale', r['scale'], 'boss', r['boss'], len(r['frames']), 'frames', r['roles'])
