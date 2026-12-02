"""room_ours.py GLOB: room.py's summary from our recordings (type 120 waves, type 8 pillar hitpoints)."""
import json, glob, sys, statistics as st, collections
lows = collections.defaultdict(list); means = collections.defaultdict(list); fell = collections.Counter(); ends = []
for f in glob.glob(sys.argv[1]):
    hp = {}; mx = {}
    marks = {}
    for l in open(f):
        e = json.loads(l)
        if e.get('type') == 8 and e['npc']['id'] == 8358:
            k = (e['xCoord'], e['yCoord']); hp[k] = (e['npc']['hitpoints'] >> 16); mx[k] = e['npc']['hitpoints'] & 0xffff
        if e.get('type') == 120:
            w = e['nyloWave']['wave']
            if w in (10, 14, 20, 25, 31): marks[w] = {k: hp[k] * 100 / mx[k] for k in hp}
    for w, v in marks.items():
        if v: lows[w].append(min(v.values())); means[w].append(st.mean(v.values()))
    end = {k: hp[k] * 100 / mx[k] for k in hp}
    fell[sum(1 for v in end.values() if v <= 0) + (4 - len(end))] += 1
    ends.append(min(end.values()) if end else 0)
print(' '.join(f'w{w} low {st.median(lows[w]):.0f}/avg {st.median(means[w]):.0f}' for w in sorted(lows)), f'| end low {st.median(ends):.0f}, fallen {dict(fell)}')
