"""chins.py <label> <file|dir>...: per room and seat-style, chinchompas thrown and the weapons of prefires (attacks in the 2
ticks before a wave spawns), from Blert events or server recordings."""
import json, os, sys, statistics as st
from collections import Counter, defaultdict
OBJ = json.load(open('/home/claude/work/objnames.json'))
def name(i):
    n = OBJ.get(str(i), str(i))
    for k, v in {'chinchompa': 'chin', 'twisted_bow': 'tbow', 'toxic_blowpipe': 'bp', 'eye_of_ayak': 'ayak', 'ascension': 'xbow',
                 'scythe': 'scythe', 'tumekens': 'shadow', 'sulphur': 'blades', 'dragon_claws': 'claws', 'zoryas': 'tome',
                 'obligator': 'obligator', 'ancient_sceptre': 'barrage', 'kodai': 'barrage', 'dinhs': 'dinh', 'dual_mac': 'macuahuitl'}.items():
        if n.startswith(k) or k in n:
            return v
    return n
def files(args):
    for a in args:
        if os.path.isdir(a):
            yield from (os.path.join(a, f) for f in sorted(os.listdir(a)) if (f.endswith('.json') and f != 'index.json') or f.endswith('.jsonl'))
        else:
            yield a
label = sys.argv[1]
chins, pre, rooms = [], Counter(), 0
per_player = []
for f in files(sys.argv[2:]):
    ev = [json.loads(l) for l in open(f)] if f.endswith('.jsonl') else json.load(open(f))
    if not isinstance(ev, list):
        continue
    waves = sorted(e['tick'] for e in ev if e['type'] == 120)
    atk = [e for e in ev if e['type'] == 5]
    if not atk:
        continue
    rooms += 1
    by = Counter()
    for e in atk:
        w = name((e['attack'].get('weapon') or {}).get('id'))
        if w == 'chin':
            by[e['player']['name']] += 1
        if any(0 < t - e['tick'] <= 2 for t in waves):
            pre[w] += 1
    players = {e['player']['name'] for e in atk}
    chins.append(sum(by.values()))
    per_player += [by[p] for p in players]
tot = sum(pre.values())
print(f'{label}: {rooms} rooms | chins a room mean {st.mean(chins):.1f} median {st.median(chins)} | a player mean {st.mean(per_player):.1f} max {max(per_player)} | prefires: ' + ', '.join(f'{w} {c / tot:.0%}' for w, c in pre.most_common(6)))
