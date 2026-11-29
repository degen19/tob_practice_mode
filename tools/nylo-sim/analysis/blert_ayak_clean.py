"""blert_ayak_clean.py <dir>...: Ayak casts on full-HP nylos no one else attacks within 6 ticks; share that die on landing."""
import json, os, sys
from collections import defaultdict
AYAK = int(os.environ.get("WEAPON", 31113))
BIG = set(range(8345, 8348)) | {8351, 8352, 8353}
res = defaultdict(lambda: [0, 0, []])
mx = defaultdict(int)
for d in sys.argv[1:]:
    for f in os.listdir(d):
        if f == 'index.json':
            continue
        ev = json.load(open(os.path.join(d, f)))
        if not isinstance(ev, list):
            continue
        hp = defaultdict(dict)
        death = {}
        atk = defaultdict(list)
        for e in ev:
            if e['type'] in (7, 8) and 'npc' in e:
                hp[e['npc']['roomId']][e['tick']] = e['npc']['hitpoints']
            elif e['type'] == 9:
                death[e['npc']['roomId']] = e['tick']
            elif e['type'] == 5:
                t = e['attack'].get('target')
                if t:
                    atk[t['roomId']].append((e['tick'], (e['attack'].get('weapon') or {}).get('id'), e['attack'].get('distanceToTarget', 1), t['id']))
        for rid, lst in atk.items():
            for i, (t, w, dist, nid) in enumerate(lst):
                if w not in (AYAK, *([28688] if AYAK == 12926 else [])) or not (8342 <= nid <= 8353):
                    continue
                land = t + 1 + (1 + dist) // 3
                if any(t - 6 <= t2 <= land for j, (t2, _, _, _) in enumerate(lst) if j != i):
                    continue
                before = [v for tk, v in hp[rid].items() if tk <= t]
                if not before:
                    continue
                cur = max((tk for tk in hp[rid] if tk <= t))
                h = hp[rid][cur]
                if (h >> 16) != (h & 0xffff):
                    continue
                land = t + 1 + (1 + dist) // 3
                kind = 'big' if nid in BIG else 'small'
                r = res[(d.rstrip('/').split('/')[-1], kind)]
                r[0] += 1
                after = [hp[rid][tk] >> 16 for tk in sorted(hp[rid]) if land <= tk <= land + 1]
                if not after:
                    r[0] -= 1
                    continue
                left = min(after)
                r[1] += left == 0
                r[2].append((h & 0xffff) - left)
                mx[kind] = max(mx[kind], (h & 0xffff) - left)
for k, (n, kill, dm) in sorted(res.items()):
    print(k, 'casts', n, 'kill %.2f' % (kill / n if n else 0), 'zero-dmg %.2f' % (dm.count(0) / len(dm)), 'mean seen %.1f' % (sum(dm) / len(dm)))
