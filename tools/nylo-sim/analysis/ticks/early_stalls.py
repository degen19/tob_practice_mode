"""early_stalls.py: stalls before the cap rises (waves 2-20) per room by size: Blert (event 121) vs the traced builds
(/tmp/es_<build>_<size>_<i>.log), with what was alive at the bots' stalls."""
import glob, json, os, re
from collections import Counter
for n in (2, 3, 4, 5):
    d = f'/home/claude/blertdata/nylo/{n}'; c = Counter(); rooms = 0
    for f in os.listdir(d):
        if f == 'index.json': continue
        ev = json.load(open(os.path.join(d, f)))
        if not isinstance(ev, list): continue
        rooms += 1
        for e in ev:
            if e['type'] == 121 and e['nyloWave']['wave'] <= 20: c[e['nyloWave']['wave']] += 1
    line = f'{n}s Blert {sum(c.values()) / rooms:.2f}'
    for b in ('gLt', 'g6t'):
        logs = glob.glob(f'/tmp/es_{b}_{n}_*.log')
        if not logs: continue
        st, rooms_b, what = Counter(), 0, Counter()
        for log in logs:
            txt = open(log, errors='ignore').read()
            rooms_b += len(re.findall(r'Vasilias at room tick', txt))
            for m in re.finditer(r'nylostall \S+ w(\d+) t\d+ alive (.*?) dying (\d+)', txt):
                w = int(m.group(1))
                if w <= 20:
                    st[w] += 1
                    what.update(re.sub(r'^w\d+', '', x) + ('-old' if int(re.match(r'w(\d+)', x).group(1)) < w - 2 else '') for x in m.group(2).split())
        if rooms_b:
            label = 'live' if b == 'gLt' else 'schedule'
            line += f' | {label} {sum(st.values()) / rooms_b:.2f} ({" ".join(f"w{w}:{v}" for w, v in sorted(st.items()))}) alive at them: {dict(what.most_common(5))}'
    print(line)
