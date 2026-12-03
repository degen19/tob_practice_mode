"""leave_elite.py SIZE (Blert's fastest rooms in blertdata/elite): nylo_leave.tsv rows - per wave nylo, how often the fast quarter of Blert rooms left it to run out,
by the live count at its wave's spawn (<=12, 13-14, 15+) and, from wave 26, the stalls so far (0, 1+).
Rows: size, key, alive bucket, stall bucket, share left (%), rooms. Only rows left 15%+ of the time from 8+ rooms."""
import sys, json, gzip, collections
ARGV = list(sys.argv)
exec(open('/home/claude/work/paths/sweep.py').read().split("files = [] if")[0])
size = int(ARGV[1])
L = json.load(open(f'/home/claude/blertdata/elite/{size}/list.json'))
cut = 10 ** 6
c = collections.defaultdict(lambda: [0, 0])
def ab(a): return 0 if a <= 12 else 1 if a <= 14 else 2
for r in L:
    if r['ticks'] > cut: continue
    f = f"/home/claude/blertdata/elite/{size}/{r['uuid']}.json.gz"
    try: s = extract(f)
    except Exception: continue
    ev = json.load(gzip.open(f, 'rt'))
    waves = {e['nyloWave']['wave']: e for e in ev if e.get('type') == 120}
    stalls = sorted(e['tick'] for e in ev if e.get('type') == 121)
    for k, p in s['npos'].items():
        parts = k.split(':')
        if len(parts) != 4 or parts[0] == 'wNone': continue
        w = int(parts[0][1:]); wv = waves.get(w)
        if not wv: continue
        ts = sorted(p); hs = s['hp'].get(k, []); dead = next((t for t, h in hs if h <= 0), None)
        left = ((dead if dead is not None else ts[-1]) - ts[0]) >= 50
        sb = (1 if sum(1 for t in stalls if t < wv['tick']) else 0) if w >= 26 else -1
        c[(k, ab(wv['nyloWave']['nylosAlive']), sb)][0 if left else 1] += 1
print(f"# size\tkey\talive bucket (0: <=12, 1: 13-14, 2: 15+ live at its wave's spawn)\tstall bucket (-1: any, 0: none yet, 1: 1+)\tleft %\trooms - Blert's fast quarter (<= {cut} ticks) leaving a nylo to run out")
for (k, a, sb), (l, kk) in sorted(c.items(), key=lambda x: (int(x[0][0].split(':')[0][1:]), x[0])):
    n = l + kk
    if n >= 8 and l / n >= 0.15: print(f"{size}\t{k}\t{a}\t{sb}\t{l * 100 // n}\t{n}")
