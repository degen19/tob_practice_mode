"""blert_scythe.py <dir>: scythe swings a room at small nylos, and the share with no other live nylo next to the target."""
import json, os, sys
SCYTHES = {22325, 25736, 25739, 22486}
BIG = set(range(8345, 8348)) | {8351, 8352, 8353}
d = sys.argv[1]; rooms = 0; small = lone = big = 0
for f in os.listdir(d):
    if f == 'index.json':
        continue
    ev = json.load(open(os.path.join(d, f)))
    if not isinstance(ev, list) or not any(e['type'] == 123 for e in ev):
        continue
    rooms += 1
    pos = {}
    for e in ev:
        n = e.get('npc')
        if e['type'] in (7, 8) and n and 8342 <= n['id'] <= 8353:
            pos[n['roomId']] = (e['xCoord'], e['yCoord'], n['id'] in BIG, n['hitpoints'] >> 16)
        elif e['type'] == 5 and (e['attack'].get('weapon') or {}).get('id') in SCYTHES:
            t = (e['attack'].get('target') or {}).get('roomId')
            if t not in pos:
                continue
            tx, ty, tb, _ = pos[t]
            if tb:
                big += 1
                continue
            small += 1
            near = 0
            for r, (x, y, b, hp) in pos.items():
                if r == t or hp <= 0:
                    continue
                s = 2 if b else 1
                if x - 1 <= tx <= x + s and y - 1 <= ty <= y + s:
                    near += 1
            lone += near == 0
print(d, 'rooms', rooms, 'scythe/room on smalls %.1f bigs %.1f' % (small / rooms, big / rooms), 'lone smalls %.0f%%' % (100 * lone / max(small, 1)))
