"""checkdiff.py NAME: at the first wave check the replay decides differently, which nylos each room counts: ours from
the trace, Blert's by its own rule (alive, a killed small for 2 ticks, a killed big until its splits, not once expired)."""
import json, re, sys, subprocess
n = sys.argv[1]
out = subprocess.run(['python3', '-I', 'checks.py', n], capture_output=True, text=True).stdout
m = re.search(r'^t(\d+) w(\d+)', out, re.M)
if not m: print(out); sys.exit()
T = int(m.group(1)); print(out.splitlines()[0])
hp = {}
for l in open(f'scripts/{n}.tsv'):
    f = l.rstrip('\n').split('\t')
    if f[0] == 'hp': hp.setdefault(f[1], []).append((int(f[2]), int(f[3])))
def counted(k):
    s = hp[k]; born = s[0][0]
    if born > T: return False
    z = next((t for t, h in s if h == 0), None)
    if z is None or z > T: return True
    if k.endswith(':B') and k.count(':') == 3:
        kid = hp.get(k + ':0'); split = kid[0][0] if kid else z + 7
        return z - born < 55 and T < split
    return z - born < 52 and T < z + 2
blert = {k for k in hp if counted(k)}
log = open(f'logs/{n}.log', errors='ignore').read()
line = re.search(rf'nylocheck t{T} w\d+ count (\d+) dying (\d+) (.*)', log)
ours = {k for k in line.group(3).split() if not k.endswith('(x)')}
fates = {k: (int(t), w) for t, w, k in re.findall(r'nylofate \S+ t(\d+) \S+ \S+ (\w+) .*?key (\S+)', log)}
print(f'Blert counts {len(blert)}, ours {len(ours)} alive + {line.group(2)} dying')
for k in sorted(blert - ours): print(f'  Blert counts, ours not: {k:18} blert {hp[k][:4]}  ours {fates.get(k)}')
for k in sorted(ours - blert): print(f'  ours counts, Blert not: {k:18} blert {hp[k][:4] if k in hp else None}  ours {fates.get(k)}')
