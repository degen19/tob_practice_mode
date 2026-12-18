import json, sys, os, collections, glob
STALL = {1061: 'Humid', 1062: 'SBS', 1074: 'Kit', 728: 'Contact'}
BOSS = {}
for i in list(range(8360, 8366)) + list(range(10814, 10820)) + list(range(10822, 10828)): BOSS[i] = 'Maiden'
for i in (8359, 10812, 10813): BOSS[i] = 'Bloat'
for i in list(range(8354, 8356)) + list(range(10786, 10788)) + list(range(10790, 10793)) + [8355, 8356, 8357, 10787, 10788, 10789, 10808, 10809, 10810, 10811]: BOSS.setdefault(i, 'Nylo')
for i in (8387, 8388, 10864, 10865, 10867, 10868): BOSS[i] = 'Sote'
for i in (8338, 8339, 8340, 8341, 10766, 10767, 10768, 10769, 10770, 10771, 10772): BOSS[i] = 'Xarpus'
for i in range(8369, 8376): BOSS[i] = 'Verzik'

def load(path):
    ticks = []
    with open(path) as f:
        for l in f:
            try: d = json.loads(l)
            except Exception: continue
            if d.get('type') == 'tick': ticks.append(d)
            elif d.get('type') == 'start': ticks.append(d)
    return ticks

def cheb(a, b):
    if a is None or b is None or a[2] != b[2]: return None
    return max(abs(a[0]-b[0]), abs(a[1]-b[1]))

def analyse(path, out):
    rows = load(path)
    me = None
    ticks = []
    for d in rows:
        if d.get('type') == 'start': me = d.get('self'); continue
        ticks.append(d)
    pos = []; spots = []; room = []; clicks = []; dest = []; tgts = []; npcpos = []
    seen = set(); hits = []; projs = []; prays = []
    for d in ticks:
        p = {}; s = collections.defaultdict(set); tg = {}
        npcpos.append({n.get('i'): (n.get('id'), tuple(n['pos']) if n.get('pos') else None) for n in d.get('npcs', []) or []})
        for pl in d.get('players', []) or []:
            if 'pos' in pl: p[pl['name']] = tuple(pl['pos'])
            tg[pl['name']] = pl.get('tgt')
        for e in d.get('ev', []) or []:
            if e.get('e') == 'spotanim' and isinstance(e.get('actor'), dict) and 'p' in e['actor']:
                for sp in e.get('spots', []):
                    key = (e['actor']['p'], sp[0], sp[2] if len(sp) > 2 else None)
                    if sp and sp[0] in STALL and key not in seen:
                        seen.add(key); s[e['actor']['p']].add(sp[0])
        r = None
        for n in d.get('npcs', []) or []:
            if n.get('id') in BOSS: r = BOSS[n['id']]; break
        hh = collections.Counter(); pp = collections.Counter()
        for e in d.get('ev', []) or []:
            if e.get('e') == 'hitsplat' and isinstance(e.get('actor'), dict) and 'p' in e['actor']: hh[e['actor']['p']] += 1
            if e.get('e') == 'projectile' and isinstance(e.get('tgt'), dict) and 'p' in e['tgt']: pp[e['tgt']['p']] += 1
        hits.append(hh); projs.append(pp); prays.append((d.get('self') or {}).get('prayers'))
        tgts.append(tg); pos.append(p); spots.append(s); room.append(r)
        clicks.append([e for e in (d.get('ev') or []) if e.get('e') == 'click'])
        dest.append((d.get('self') or {}).get('dest'))
    # old format: spot list on player
    if not any(spots):
        prev = {}
        for i, d in enumerate(ticks):
            cur = {}
            for pl in d.get('players', []) or []:
                sp = set(x for x in (pl.get('spot') or []) if x in STALL)
                cur[pl['name']] = sp
                new = sp - prev.get(pl['name'], set())
                if new: spots[i][pl['name']] |= new
            prev = cur
    for i in range(3, len(ticks) - 7):
        for name, ids in spots[i].items():
            def mv(k):
                return cheb(pos[k-1].get(name), pos[k].get(name))
            seq = [mv(k) for k in range(i-2, i+7)]
            if any(x is None for x in seq): continue
            sts = [ticks[k].get('st') for k in range(i-3, i+7)]
            if all(v is not None for v in sts) and any(sts[j+1]-sts[j] != 1 for j in range(len(sts)-1)): continue
            out.append(dict(file=os.path.basename(path), tick=i, name=name, self=(name == me), spell=STALL[min(ids)],
                            hits=[hits[k].get(name, 0) for k in range(i-3, i+6)], projs=[projs[k].get(name, 0) for k in range(i-6, i+3)], prays=prays[i] if name == me else None,
                            room=room[i], seq=seq, tgt=[tgts[k].get(name) for k in range(i-1, i+4)],
                            tgtmove=[(lambda t: (npcpos[i].get(t.get('n')) or (None,None))[0] if t and 'n' in t else None)(tgts[i].get(name))] + [ (lambda t: cheb((npcpos[k-1].get(t.get('n')) or (0,None))[1], (npcpos[k].get(t.get('n')) or (0,None))[1]) if t and 'n' in t else None)(tgts[i].get(name)) for k in range(i-1,i+4)],
                            clicks=[[k - i, c.get('option'), c.get('target', '')[:30]] for k in range(i-1, i+5) for c in clicks[k]] if name == me else None,
                            dest=[dest[k] for k in range(i-1, i+6)] if name == me else None))

if __name__ == "__main__":
    out = []
    for p in sys.argv[1:]:
        try: analyse(p, out)
        except Exception as ex: print('ERR', p, ex, file=sys.stderr)
    json.dump(out, sys.stdout)
