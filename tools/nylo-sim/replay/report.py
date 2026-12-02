"""report.py [LIST]: every replayed room against its Blert room - Vasilias's tick, how many waves spawn on Blert's tick,
clicks that swung / didn't / found nothing, tiles drifted, and how our hits land against Blert's (per weapon: ticks
between Blert's first damaging hit on a nylo and ours)."""
import glob, json, re, sys, statistics as st
from collections import Counter, defaultdict

names = [l.strip()[:-4] for l in open(sys.argv[1])] if len(sys.argv) > 1 else [p.split('/')[-1][:-4] for p in glob.glob('/home/claude/work/replay/logs/*.log')]
rows, land, noswing = [], defaultdict(list), Counter()
for name in names:
    logp = f'/home/claude/work/replay/logs/{name}.log'
    try: log = open(logp, errors='ignore').read()
    except OSError: continue
    end = re.search(r'nyloreplay \S+ end room t\d+ boss t(\d+) blert t(\d+)', log)
    if not end: continue
    scale, bucket = name.split('_')[:2]
    script = open(f'/home/claude/work/replay/scripts/{name}.tsv').read().splitlines()
    uuid = next(l.split('\t')[2] for l in script if l.startswith('meta\tsource'))
    ev = json.load(open(f'/home/claude/blertdata/replay/{scale}/{bucket}/{uuid}.json'))
    bw = {e['nyloWave']['wave']: e['tick'] for e in ev if e.get('type') == 120}
    ours = {int(w): int(t) for w, t in re.findall(r'wave (\d+) at t(\d+)', log)}
    through = next((w - 1 for w in range(1, 32) if bw.get(w) != ours.get(w)), 31)
    clicks = len(re.findall(r'nyloreplay \S+ plan ', log)); swings = len(re.findall(r'nyloreplay \S+ swing ', log))
    lost = len(re.findall(r'nyloreplay \S+ lost ', log)); drift = len(re.findall(r'nyloreplay \S+ drift ', log))
    rows.append((scale, bucket, int(end.group(2)), int(end.group(1)), through, clicks, swings, lost, drift, name))
    blert_first = {}
    for l in script:
        f = l.split('\t')
        if f[0] == 'atk' and int(f[8]) > 0 and f[5] not in blert_first: blert_first[f[5]] = (int(f[9]), f[6])
    ours_first = {}
    for t, k, d in re.findall(r'nyloreplay hit t\d+ b(\d+) (\S+) \S+ (\d+) hp', log):
        if int(d) > 0 and k not in ours_first: ours_first[k] = int(t)
    for k, (bt, weapon) in blert_first.items():
        if k in ours_first and abs(ours_first[k] - bt) <= 6: land[weapon].append(ours_first[k] - bt)
    for w, d, sees in re.findall(r'noswing b\d+ p\d+ (\S+) \S+ dist (\d+) sees (\w+)', log):
        noswing[(w, int(d), sees)] += 1
print('| scale | bucket | Blert boss | ours | waves on Blert tick | clicks | swung | lost | drift ticks | room |')
print('|---|---|---|---|---|---|---|---|---|---|')
for r in sorted(rows):
    print(f'| {r[0]} | {r[1]} | {r[2]} | {r[3]} ({r[3] - r[2]:+d}) | {r[4]}/31 | {r[5]} | {r[6]} | {r[7]} | {r[8]} | {r[9][-8:]} |')
by = defaultdict(list)
for r in rows: by[r[0]].append(r[3] - r[2])
print('\nmean boss offset by scale:', {k: round(st.mean(v), 1) for k, v in sorted(by.items())}, ' rooms within 4 ticks:', sum(1 for r in rows if abs(r[3] - r[2]) <= 4), 'of', len(rows))
print('\nfirst damaging hit, ours minus Blert (ticks), by weapon:')
for w, v in sorted(land.items(), key=lambda x: -len(x[1])):
    if len(v) >= 5: print(f'  {w:22} n={len(v):4}  mean {st.mean(v):+.2f}  ' + ' '.join(f'{k:+d}:{c}' for k, c in sorted(Counter(v).items())))
print('\nclicks our server would not swing (weapon, distance, line of sight):')
for (w, d, sees), c in noswing.most_common(15): print(f'  {c:3}  {w} at {d} tiles, sight {sees}')
