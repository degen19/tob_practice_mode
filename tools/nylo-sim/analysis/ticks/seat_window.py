"""seat_window.py SIZE WAVE LO HI: per Blert room, every attack from WAVE's spawn+LO to spawn+HI - who (main style), what
(attack type, weapon), on what (wave, lane, big/small, colour of the target), from where (room-local)."""
import json, glob, sys, collections
n, W, LO, HI = map(int, sys.argv[1:5])
MAGE = {31113, 21006, 27275, 22323, 12904, 34725}; RANGE = {20997, 12926, 28688, 11959, 26374, 11785}
IDS = {8342: 'sM', 8343: 'sR', 8344: 'sG', 8345: 'BM', 8346: 'BR', 8347: 'BG', 8348: 'sM', 8349: 'sR', 8350: 'sG', 8351: 'BM', 8352: 'BR', 8353: 'BG'}
def lane(x, y): return 'W' if x < 3290 else 'E' if x > 3302 else 'S'
out = collections.Counter(); rooms = 0
for f in glob.glob(f'/home/claude/blertdata/tome/{n}/*.json') + glob.glob(f'/home/claude/blertdata/nylo/{n}/*.json'):
    ev = json.load(open(f)); spawn = {}; info = {}; waveAt = {}
    for e in ev:
        if e.get('type') == 120: waveAt[e['nyloWave']['wave']] = e['tick']
        if e.get('type') == 7 and e['npc']['id'] in IDS:
            nl = e['npc'].get('nylo') or {}
            info[e['npc']['roomId']] = (nl.get('wave'), lane(e['xCoord'], e['yCoord']) if nl.get('parentRoomId', 0) == 0 else 'split', IDS[e['npc']['id']])
    if W not in waveAt: continue
    rooms += 1
    per = collections.defaultdict(collections.Counter)
    for e in ev:
        if e.get('type') == 5:
            w = (e['attack'].get('weapon') or {}).get('id'); per[e['player']['name']]['G' if w in MAGE else 'R' if w in RANGE else 'M'] += 1
    seen = set()
    for e in ev:
        if e.get('type') == 5 and waveAt[W] + LO <= e['tick'] <= waveAt[W] + HI:
            p = e['player']['name']; role = per[p].most_common(1)[0][0]
            t = info.get((e['attack'].get('target') or {}).get('roomId'), ('?', '?', '?'))
            key = (role, e['tick'] - waveAt[W], e['attack']['type'], f'w{t[0]}{t[1]}{t[2]}', (e['xCoord'] - 3264, e['yCoord'] - 4224))
            if (p, e['tick']) in seen: continue
            seen.add((p, e['tick'])); out[key[:4]] += 1
print(rooms, 'rooms')
for k, v in sorted(out.items(), key=lambda kv: -kv[1])[:30]: print(v, k)
