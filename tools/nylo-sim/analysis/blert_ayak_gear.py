"""blert_ayak_gear.py <dir>: what each style of player wears (per slot) when it casts the Eye of Ayak at Nylocas."""
import json, os, sys
from collections import Counter, defaultdict
names = json.load(open('/home/claude/work/objnames.json'))
SLOTS = {0: 'head', 1: 'cape', 2: 'neck', 4: 'weapon', 5: 'body', 6: 'shield', 7: 'legs', 8: 'hands', 9: 'feet', 10: 'ring'}
MAGE = {31113, 21006, 27275, 22323, 12904, 28266, 29889}
d = sys.argv[1]
by = defaultdict(lambda: defaultdict(Counter))
casts = Counter()
for f in os.listdir(d):
    if f == 'index.json':
        continue
    ev = json.load(open(os.path.join(d, f)))
    if not isinstance(ev, list):
        continue
    worn = defaultdict(dict)
    usage = defaultdict(Counter)
    for e in ev:
        if e['type'] == 5:
            usage[e['player']['name']][(e['attack'].get('weapon') or {}).get('id')] += 1
    for e in ev:
        if e['type'] == 4:
            for x in e['player'].get('equipmentDeltas', []) or []:
                slot = (x >> 48) & 0x1f
                item = (x >> 32) & 0xffff
                added = (x >> 31) & 1
                if added:
                    worn[e['player']['name']][slot] = item
                elif worn[e['player']['name']].get(slot) == item:
                    del worn[e['player']['name']][slot]
        elif e['type'] == 5 and (e['attack'].get('weapon') or {}).get('id') == 31113:
            n = e['player']['name']
            u = usage[n]
            role = 'mage' if sum(u[k] for k in MAGE) > sum(u.values()) / 3 else 'other'
            casts[role] += 1
            for s, nm in SLOTS.items():
                by[role][nm][names.get(str(worn[n].get(s)), str(worn[n].get(s)))] += 1
for role in by:
    print(role, casts[role])
    for nm, c in by[role].items():
        print('  ', nm, ', '.join(f'{k} {v * 100 // casts[role]}%' for k, v in c.most_common(3)))
