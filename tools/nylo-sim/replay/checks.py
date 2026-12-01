"""checks.py NAME: our wave checks against Blert's - the first tick the two rooms decide differently (spawn or stall),
with both counts and our nylos at it."""
import json, re, sys
n = sys.argv[1]
scale, bucket = n.split('_')[:2]
uuid = [l.split('\t')[2].strip() for l in open(f'scripts/{n}.tsv') if l.startswith('meta\tsource')][0]
ev = json.load(open(f'/home/claude/blertdata/replay/{scale}/{bucket}/{uuid}.json'))
blert = {e['tick']: (e['type'], e['nyloWave']['nylosAlive'], e['nyloWave']['wave']) for e in ev if e.get('type') in (120, 121)}
log = open(f'logs/{n}.log', errors='ignore').read()
ours = {int(t): (int(w), int(c), int(d), rest) for t, w, c, d, rest in re.findall(r'nylocheck t(\d+) w(\d+) count (\d+) dying (\d+) (.*)', log)}
same = 0
for t in sorted(set(blert) | set(ours)):
    if t == 0: continue
    b, o = blert.get(t), ours.get(t)
    if b is None or o is None:
        print(f't{t}: Blert {b and ("stall" if b[0] == 121 else "spawn") + f" w{b[2]}"}  ours {o and f"check w{o[0]} count {o[1]}"}'); break
    cap = 12 if o[0] < 20 else 24
    sb, so = b[0] == 121, o[1] >= cap
    if sb != so:
        print(f't{t} w{o[0]}: Blert {"stalls" if sb else "spawns"} (count {b[1]}), ours {"stalls" if so else "spawns"} (count {o[1]}, dying {o[2]})\n   {o[3][:400]}'); break
    same += 1
print(same, 'checks decided alike before that')
