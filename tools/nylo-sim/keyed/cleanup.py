"""cleanup.py SIZE GLOB: ticks from wave 31's spawn to the boss, and wave 31's spawn tick, Blert's fast quarter vs our
recordings (both Blert-format: type 120 waves, the boss as npc 8354-8357)."""
import sys, json, gzip, glob, statistics as st
def one(ev):
    w31 = next((e['tick'] for e in ev if e.get('type') == 120 and e['nyloWave']['wave'] == 31), None)
    boss = min((e['tick'] for e in ev if e.get('type') in (7, 8) and 8354 <= (e.get('npc') or {}).get('id', 0) <= 8357), default=None)
    return w31, boss
size = int(sys.argv[1])
L = json.load(open(f'/home/claude/blertdata/wide/{size}/list.json'))
cut = sorted(r['ticks'] for r in L)[len(L) // 4]
B = [one(json.load(gzip.open(f"/home/claude/blertdata/wide/{size}/{r['uuid']}.json.gz", 'rt'))) for r in L if r['ticks'] <= cut]
O = [one([json.loads(l) for l in open(f)]) for f in glob.glob(sys.argv[2])]
for name, R in (('Blert', B), ('ours', O)):
    R = [(a, b) for a, b in R if a and b]
    print(f'{name} ({len(R)}): wave 31 at median {st.median(a for a, b in R)}, boss at {st.median(b for a, b in R)}, cleanup median {st.median(b - a for a, b in R)} mean {st.mean(b - a for a, b in R):.1f}')
