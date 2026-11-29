"""bot_ticks.py <label> <server log> <batch result>: per seat, damage ticks (sim cooldowns summed over each attack in the
nylolane trace) and ticks lost (2 ticks before wave 1, room tick 4, to Vasilias, minus damage ticks)."""
import re, sys, statistics as st, subprocess, json
from collections import defaultdict
SPEED = json.loads(subprocess.check_output(['node', '-e', "const {WEAPONS}=require('/home/claude/tob_practice_mode/tools/nylo-sim/sim');console.log(JSON.stringify(Object.fromEntries(Object.entries(WEAPONS).map(([k,v])=>[k,v.speed]))))"]))
label, log, res = sys.argv[1:4]
boss = {m.group(1): int(m.group(2)) for m in re.finditer(r'(\S+) nylo\S* trio.*?Vasilias at room tick (\d+)', open(res, errors='ignore').read())}
if not boss:
    boss = {}
    for l in open(res, errors='ignore'):
        m = re.search(r'Vasilias at room tick (\d+)', l)
        if m: boss[l.split()[0].split(':')[-1] if False else str(len(boss))] = int(m.group(1))
atk = defaultdict(lambda: defaultdict(list))
for l in open(log, errors='ignore'):
    if l.startswith('nylolane '):
        f = l.split(); atk[f[1]][f[2]].append((int(f[6]), f[3]))
per = defaultdict(lambda: [[], []])
ends = sorted(boss.values())
for room, seats in atk.items():
    last = max(t for a in seats.values() for t, _ in a)
    end = last + 1
    L = last - 2
    for seat, a in seats.items():
        dmg = sum(SPEED.get(w, 4) for t, w in a if t < end)
        per[seat][0].append(dmg); per[seat][1].append(L - dmg)
print(f'## {label}: {len(atk)} rooms')
for seat, (dm, lost) in sorted(per.items()):
    print(f'  {seat:>2}: damage ticks {st.mean(dm):6.1f} | ticks lost {st.mean(lost):5.1f} ({st.mean(lost) / (st.mean(dm) + st.mean(lost)):.0%})')
