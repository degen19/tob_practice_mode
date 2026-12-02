"""dinh_snap.py OUT.tsv SRC:SIZE:GLOB...: every Dinh's spec in a set of Nylocas rooms (Blert .json or server .jsonl) with
the room around it - wave, age of the wave, live count against the cap, what was in the bash (melee-coloured within 5 of the
player), what it was swung on, and how many it killed in the next 3 ticks."""
import json, glob, sys
from collections import defaultdict

DINH = 21015
IDS = {8342: (0, 0, 0), 8343: (1, 0, 0), 8344: (2, 0, 0), 8345: (0, 1, 0), 8346: (1, 1, 0), 8347: (2, 1, 0),
       8348: (0, 0, 1), 8349: (1, 0, 1), 8350: (2, 0, 1), 8351: (0, 1, 1), 8352: (1, 1, 1), 8353: (2, 1, 1)}


def load(p):
    ev = [json.loads(l) for l in open(p) if l.strip()] if p.endswith('.jsonl') else json.load(open(p))
    for e in ev:
        if e.get('type') == 1000:
            h = e['hit']
            e.update(type=5, player={'name': h['player']}, attack={'type': 24 if h['weapon'] == DINH else 0, 'weapon': {'id': h['weapon']}, 'target': {'roomId': h['roomId']}})
    return ev


def dist(px, py, x, y, size):
    dx = 0 if x <= px <= x + size - 1 else min(abs(px - x), abs(px - (x + size - 1)))
    dy = 0 if y <= py <= y + size - 1 else min(abs(py - y), abs(py - (y + size - 1)))
    return max(dx, dy)


def room(src, size, path):
    ev = load(path)
    boss = next((e['tick'] for e in ev if e.get('type') in (123,) or (e.get('type') in (7, 8) and 8354 <= e['npc']['id'] <= 8357)), None)
    by = defaultdict(list)
    for e in ev:
        if 'tick' in e: by[e['tick']].append(e)
    if not by: return []
    end = max(by)
    wave, waveAt, born, ppos, out = 0, 0, {}, {}, []
    live = {}
    snaps = {}
    waveOf, posOf = {}, {}
    for t in range(end + 1):
        cur = {}
        for e in by.get(t, []):
            ty = e.get('type')
            if ty == 120:
                wave, waveAt = e['nyloWave']['wave'], t
            elif ty == 4:
                ppos[e['player']['name']] = (e['xCoord'], e['yCoord'])
            elif ty in (7, 8) and e['npc']['id'] in IDS:
                rid = e['npc']['roomId']
                born.setdefault(rid, t)
                hp = e['npc']['hitpoints'] >> 16
                if hp > 0:
                    cur[rid] = (e['xCoord'], e['yCoord'], *IDS[e['npc']['id']], hp)
        live[t] = cur
        waveOf[t] = (wave, waveAt)
        posOf[t] = dict(ppos)
        for e in by.get(t, []):
            if e.get('type') == 5 and (e['attack'].get('weapon') or {}).get('id') == DINH and e['attack'].get('type') == 24:
                if all(o['player']['name'] != e['player']['name'] for o in snaps.get(t, [])): snaps.setdefault(t, []).append(e)
    for t, es in snaps.items():
        for e in es:
            name = e['player']['name']
            px, py = posOf[t].get(name) or (e['xCoord'], e['yCoord'])
            wave, waveAt = waveOf[t]
            room_now = live.get(t - 1) or live[t]
            tgt = (e['attack'].get('target') or {}).get('roomId')
            inbash = [r for r, (x, y, s, big, ag, hp) in room_now.items() if s == 0 and dist(px, py, x, y, 2 if big else 1) <= 5]
            bigs = sum(1 for r in inbash if room_now[r][3])
            later = live.get(t + 3, {})
            kills = sum(1 for r in inbash if r not in later)
            cleanup = wave >= 31
            tg = room_now.get(tgt)
            out.append(dict(src=src, size=size, room=path.split('/')[-1][-30:], player=name, tick=t, wave=wave, age=t - waveAt,
                            phase='cleanup' if cleanup else 'waves', alive=len(room_now),
                            melee=sum(1 for v in room_now.values() if v[2] == 0), inbash=len(inbash), bigs=bigs, kills=kills,
                            target=('big' if tg and tg[3] else 'small' if tg else '?'),
                            tage=(t - born[tgt]) if tgt in born else -1, boss=boss is not None and t >= boss))
    return out


rows = []
for arg in sys.argv[2:]:
    src, size, pat = arg.split(':', 2)
    for p in sorted(glob.glob(pat)):
        rows += room(src, int(size), p)
keys = ['src', 'size', 'room', 'player', 'tick', 'wave', 'age', 'phase', 'alive', 'melee', 'inbash', 'bigs', 'kills', 'target', 'tage', 'boss']
with open(sys.argv[1], 'w') as f:
    f.write('\t'.join(keys) + '\n')
    for r in rows:
        f.write('\t'.join(str(r[k]) for k in keys) + '\n')
print(len(rows), 'specs')
