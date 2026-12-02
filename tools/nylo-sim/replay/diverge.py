"""diverge.py BLERT.json SCRIPT.tsv REPLAY.log: where a replay first parts from its Blert room - the first wave that
spawns on a different tick, the nylos alive in our room at that check that Blert's had killed, and for each of them
what Blert's team did to it and what our replay did (clicks, swings, misses, hits)."""
import json, re, sys
from collections import defaultdict

ev = json.load(open(sys.argv[1]))
log = open(sys.argv[3], errors='ignore').read()
bw = {e['nyloWave']['wave']: e['tick'] for e in ev if e.get('type') == 120}
ours = {int(w): int(t) for w, t in re.findall(r'wave (\d+) at t(\d+)', log)}
first = next((w for w in range(1, 32) if bw.get(w) != ours.get(w)), None)
print(f"waves match through {(first or 32) - 1}" + (f"; wave {first}: Blert t{bw.get(first)}, ours t{ours.get(first)}" if first else ''))
if not first:
    sys.exit()
T = bw[first]
hp = defaultdict(list)
atk = defaultdict(list)
for line in open(sys.argv[2]):
    f = line.rstrip('\n').split('\t')
    if f[0] == 'hp': hp[f[1]].append((int(f[2]), int(f[3])))
    if f[0] == 'atk': atk[f[5]].append(f"b{f[1]} p{f[2]} {f[6]} dmg {f[8]} lands {f[9]}")
alive_ours = set(re.findall(r'nyloreplay hit t\d+ b\d+ (\S+) ', log))
keys = set(hp)
def blert_hp(k, t): return next((h for tt, h in reversed(hp[k]) if tt <= t), None)
dead_in_blert = {k for k in keys if (blert_hp(k, T) == 0)}
ours_events = defaultdict(list)
for line in log.splitlines():
    if line.startswith('nyloreplay '):
        for k in keys:
            if f' {k} ' in line + ' ':
                ours_events[k].append(re.sub(r'^nyloreplay \S+ ', '', line)[:110])
stall = re.search(rf'nylostall \S+ w{first} t\d+ alive (.*)', log)
print('our room at the check:', stall.group(1) if stall else '(no stall line)')
our_dead = {}
for t, k in re.findall(r'nylofate \S+ t(\d+) .*?key (\S+)', log):
    our_dead.setdefault(k, int(t))
spawned = {k for k in keys if hp[k][0][0] <= T}
suspects = [k for k in spawned if k in dead_in_blert and our_dead.get(k, 10 ** 6) > T]
print('alive in ours, dead in Blert:', sorted(suspects))
alive_blert = {k for k in spawned if (blert_hp(k, T) or 0) > 0}
reverse = [k for k in alive_blert if our_dead.get(k, 10 ** 6) <= T]
print('dead in ours, alive in Blert:', sorted(reverse), '| Blert alive at the check:', len(alive_blert))
for k in sorted(reverse)[:6]:
    print(f"  {k}: Blert hp {hp[k][:6]}  ours died t{our_dead[k]}", [e for e in ours_events[k] if 'hit' in e or 'fate' in e][:4])
for e in ev:
    if e.get('type') in (120, 121) and e['nyloWave']['wave'] in (first - 1, first): print('  blert', e['type'], e['tick'], e['nyloWave'])
for k in sorted(suspects, key=lambda k: hp[k][-1][0])[:8]:
    print(f"\n{k}: Blert hp {hp[k]}")
    for a in atk[k]: print('   blert', a)
    for e in ours_events[k][:8]: print('   ours ', e)
