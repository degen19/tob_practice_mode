"""doubling.py: how often two players spend an attack on the same small nylo at its end - an attack in the 2 ticks before
it dies (or on its death tick) when someone else had already attacked it within the 4 ticks before. Same proxy for
Blert (attack events, death events) and our traces (nyloswing with its target key, nyloq hits); for ours also the exact
count of swings whose hit never landed (the target died first).
  doubling.py blert SIZE | doubling.py ours LOG..."""
import json, glob, re, sys
from collections import defaultdict


def proxy(attacks, deaths):
    """attacks: (target, tick, player); deaths: target -> tick. Returns (doubled, total attacks on smalls)."""
    by = defaultdict(list)
    for t, k, p in attacks:
        by[t].append((k, p))
    doubled = total = 0
    for t, lst in by.items():
        total += len(lst)
        d = deaths.get(t)
        if d is None:
            continue
        for k, p in lst:
            if d - 2 <= k <= d and any(o != p and d - 4 <= k2 < k for k2, o in lst):
                doubled += 1
    return doubled, total


if sys.argv[1] == 'blert':
    SMALL = {8342, 8343, 8344, 8348, 8349, 8350}
    dd = tt = 0
    for f in glob.glob(f'/home/claude/blertdata/tome/{sys.argv[2]}/*.json'):
        ev = json.load(open(f))
        small = {e['npc']['roomId'] for e in ev if e.get('type') in (7, 8) and e['npc']['id'] in SMALL}
        deaths = {e['npc']['roomId']: e['tick'] for e in ev if e.get('type') == 9}
        att = [((e['attack'].get('target') or {}).get('roomId'), e['tick'], e['player']['name']) for e in ev if e.get('type') == 5]
        d, t = proxy([a for a in att if a[0] in small], deaths)
        dd += d; tt += t
    print(f'Blert size {sys.argv[2]}: {dd} of {tt} attacks on smalls doubled ({100 * dd / tt:.1f}%)')
else:
    dd = tt = lost = swings = 0
    for f in sys.argv[2:]:
        rooms = defaultdict(lambda: ([], {}, set(), set()))
        for line in open(f):
            if line.startswith('nyloswing '):
                m = re.search(r'^nyloswing (\S+) .* t(\d+) k(\S+)$', line.strip())
                if m:
                    room = m.group(1)
                    rooms[room][0].append((m.group(3), int(m.group(2)), line.split()[2]))
            elif line.startswith('nyloq '):
                f2 = line.split()
                room, key, t, label, dmg, hp, who = f2[1], f2[2], int(f2[3][1:]), f2[4], int(f2[5]), int(f2[7]), f2[11]
                rooms[room][3].add((key, who))
                if 'B' not in label and dmg >= hp and key not in rooms[room][1]:
                    rooms[room][1][key] = t
                if 'B' not in label:
                    rooms[room][2].add(key)
        for room, (att, deaths, small, hitters) in rooms.items():
            d, t = proxy([a for a in att if a[0] in small], deaths)
            dd += d; tt += t
            for key, k, seat in att:
                if key in small:
                    swings += 1
    print(f'ours: {dd} of {tt} swings on smalls doubled ({100 * dd / max(tt, 1):.1f}%)')
