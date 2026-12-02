"""why.py SIZE KEY[,KEY..]: for wave bigs fast rooms sometimes leave to run out, the room when it spawned - live count
at its wave's spawn vs the cap, stalls so far, the wave's spawn tick against the fastest possible (4*(w-1)+4),
and the next wave's live count - split by left vs killed."""
import sys, json, gzip, collections, statistics as st
ARGV = list(sys.argv)
exec(open('/home/claude/work/paths/sweep.py').read().split("files = [] if")[0])
size = int(ARGV[1]); keys = ARGV[2].split(',')
L = json.load(open(f'/home/claude/blertdata/wide/{size}/list.json'))
cut = sorted(r['ticks'] for r in L)[len(L) // 4]
rows = collections.defaultdict(list)
for r in L:
    if r['ticks'] > cut: continue
    f = f"/home/claude/blertdata/wide/{size}/{r['uuid']}.json.gz"
    try: s = extract(f)
    except Exception: continue
    ev = json.load(gzip.open(f, 'rt'))
    waves = {e['nyloWave']['wave']: e for e in ev if e.get('type') == 120}
    stalls = sorted(e['tick'] for e in ev if e.get('type') == 121)
    for k in keys:
        p = s['npos'].get(k)
        if not p: continue
        w = int(k.split(':')[0][1:]); ts = sorted(p)
        hs = s['hp'].get(k, []); dead = next((t for t, h in hs if h <= 0), None)
        life = (dead if dead is not None else ts[-1]) - ts[0]
        wv = waves.get(w); nx = waves.get(w + 1); n2 = waves.get(w + 2)
        if not wv: continue
        row = dict(alive=wv['nyloWave']['nylosAlive'], cap=wv['nyloWave']['roomCap'], stalls=sum(1 for t in stalls if t < wv['tick']),
                   late=wv['tick'] - (4 * (w - 1) + 4), next=nx['nyloWave']['nylosAlive'] if nx else -1, next2=n2['nyloWave']['nylosAlive'] if n2 else -1, ticks=r['ticks'])
        rows[(k, life >= 50)].append(row)
for k in keys:
    by = collections.defaultdict(lambda: [0, 0])
    for left in (True, False):
        for x in rows[(k, left)]: by[x['alive']][0 if left else 1] += 1
    print(k, ' '.join(f"alive{a}:{l * 100 // (l + kk)}%/{l + kk}" for a, (l, kk) in sorted(by.items())))
