"""bigs.py SIZE: per wave big (and per wave's smalls), how often the fast quarter of Blert rooms left it to run out
(alive 50+ ticks after spawning) instead of killing it; for bigs, its children too."""
import sys, json, gzip, collections
ARGV = list(sys.argv)
exec(open('/home/claude/work/paths/sweep.py').read().split("files = [] if")[0])
size = int(ARGV[1])
L = json.load(open(f'/home/claude/blertdata/wide/{size}/list.json'))
cut = sorted(r['ticks'] for r in L)[len(L) // 4]
left = collections.Counter(); seen = collections.Counter(); n = 0
for r in L:
    if r['ticks'] > cut: continue
    try: s = extract(f"/home/claude/blertdata/wide/{size}/{r['uuid']}.json.gz")
    except Exception: continue
    n += 1
    for k, p in s['npos'].items():
        parts = k.split(':')
        if len(parts) != 4 or parts[0] == 'wNone': continue
        ts = sorted(p); born = ts[0]
        hs = s['hp'].get(k, [])
        dead = next((t for t, h in hs if h <= 0), None)
        life = (dead if dead is not None else ts[-1]) - born
        key = (int(parts[0][1:]), parts[1] + ',' + parts[2], parts[3])
        seen[key] += 1
        if life >= 50: left[key] += 1
print(n, 'rooms <=', cut)
for key in sorted(seen):
    if key[2] == 'B' or left[key] / seen[key] >= 0.2:
        print(f'  w{key[0]:2d} {key[1]:6s} {"big" if key[2] == "B" else "small"}: left {left[key] * 100 // seen[key]}%')
