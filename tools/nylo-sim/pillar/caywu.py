"""caywu.py: Caywu's solo pillars from Blert - each pillar's live-nylo-ticks beside it, turned into health lost at the
tob-recorder solo rate (0.0999% of the bar per nylo-tick), read at waves 10, 14, 20, 25, 31 and the end of the room.
Prints the median lowest and the median of all pillars, and the same from our server's solo recordings (true hp)."""
import json, gzip, glob, collections, statistics as st, sys
RATE = 0.0999
PILLARS = {'SW': (25, 18), 'NW': (25, 29), 'SE': (36, 18), 'NE': (36, 29)}
NYLO = set(range(8342, 8358)); BIG = set(range(8348, 8354))
WAVES = (10, 14, 20, 25, 31)
def gap(x, z, s, p):
    px, pz = p
    return max(max(px - (x + s - 1), x - (px + 2), 0), max(pz - (z + s - 1), z - (pz + 2), 0))
L = json.load(open('/home/claude/blertdata/wide/1/list.json'))
cay = [r['uuid'] for r in L if r['party'] == ['Caywu']]
low = collections.defaultdict(list); mean = collections.defaultdict(list)
for u in cay:
    ev = json.load(gzip.open(f'/home/claude/blertdata/wide/1/{u}.json.gz', 'rt'))
    wave_at = {}; by_t = collections.defaultdict(list)
    for e in ev:
        if e.get('type') == 120: wave_at.setdefault(e.get('nyloWave', {}).get('wave') or e.get('wave'), e['tick'])
        if e.get('type') == 8 and 'npc' in e and e['npc'].get('id') in NYLO and (e['npc'].get('hitpoints', 0) >> 16) > 0: by_t[e['tick']].append(e)
    if not wave_at: continue
    hp = {k: 100.0 for k in PILLARS}; marks = {w: wave_at.get(w) for w in WAVES}; out = {}
    end = max(by_t) if by_t else 0
    for t in range(0, end + 1):
        for e in by_t.get(t, []):
            s = 2 if e['npc']['id'] in BIG else 1
            for k, p in PILLARS.items():
                if gap(e['xCoord'] - 3264, e['yCoord'] - 4224, s, p) == 1: hp[k] -= RATE
        for w, mt in marks.items():
            if mt == t: out[w] = dict(hp)
    out['end'] = dict(hp)
    for w, h in out.items(): low[w].append(min(h.values())); mean[w].append(st.mean(h.values()))
print(len(cay), 'Caywu solo rooms')
for w in list(WAVES) + ['end']:
    if low[w]: print(f'  wave {w}: lowest pillar {st.median(low[w]):.0f}% (median), all pillars {st.median(mean[w]):.0f}%')
