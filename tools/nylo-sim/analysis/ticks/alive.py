"""alive.py <trace>...: nylocas alive just before each wave (8-31) spawns: Blert's trios (npc updates the tick before the
spawn) vs the bots' traces (the 'alive' sample, every 2 ticks, before a nylo of the new wave first shows)."""
import json, os, re, sys, statistics as st
from collections import defaultdict
def blert():
    d = '/home/claude/blertdata/nylo/3'; per = defaultdict(list)
    for f in os.listdir(d):
        if f == 'index.json': continue
        ev = json.load(open(os.path.join(d, f)))
        if not isinstance(ev, list): continue
        waves = {e['nyloWave']['wave']: e['tick'] for e in ev if e['type'] == 120}
        alive = defaultdict(set)
        for e in ev:
            n = e.get('npc')
            if n and e['type'] in (7, 8) and 8342 <= n.get('id', 0) <= 8353: alive[e['tick']].add(n['roomId'])
        for w, t in waves.items():
            if 8 <= w <= 31 and alive.get(t - 1): per[w].append(len(alive[t - 1]))
    return per
def bots(logs):
    per = defaultdict(list)
    for log in logs:
        rooms = defaultdict(list)
        for l in open(log, errors='ignore'):
            m = re.match(r'nylo (\S+) t(\d+) alive (.*)', l)
            if m:
                tags = m.group(3).split()
                rooms[m.group(1)].append((int(m.group(2)), len(tags), max((int(re.match(r'w(\d+)', x).group(1)) for x in tags if re.match(r'w\d+', x)), default=0)))
        for samples in rooms.values():
            for (t0, n0, w0), (t1, n1, w1) in zip(samples, samples[1:]):
                for w in range(w0 + 1, w1 + 1):
                    if 8 <= w <= 31: per[w].append(n0)
    return per
b = blert()
print('wave:  ' + ' '.join(f'{w:>4}' for w in range(8, 32)))
print('Blert: ' + ' '.join(f'{st.mean(b[w]):4.1f}' if b[w] else '   -' for w in range(8, 32)))
for arg in sys.argv[1:]:
    label, logs = arg.split('=')
    p = bots(logs.split(','))
    print(f'{label:<6} ' + ' '.join(f'{st.mean(p[w]):4.1f}' if p[w] else '   -' for w in range(8, 32)))
