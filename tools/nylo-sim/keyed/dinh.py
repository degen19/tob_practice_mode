"""dinh.py SIZE [LOGGLOB]: when the melee Dinh's specs in Blert's fast rooms - the wave, and the live nylos within the
spec's reach of the target (1 tile around a 3x3 centred on it, Blert positions) - bigs and smalls; and what share of
rooms spec at all. With LOGGLOB, the same counts from our nylodinh trace."""
import sys, json, re, glob, collections
ARGV = list(sys.argv)
exec(open('/home/claude/work/paths/sweep.py').read().split("files = [] if")[0])
size = int(ARGV[1])
D = {d['protoId']: d['name'] for d in json.load(open('/home/claude/work/replay/attack_definitions.json'))}
L = json.load(open(f'/home/claude/blertdata/wide/{size}/list.json'))
cut = sorted(r['ticks'] for r in L)[len(L) // 4]
waves = collections.Counter(); reach = collections.Counter(); rooms = specroom = 0; bigsat = collections.Counter()
for r in L:
    if r['ticks'] > cut: continue
    try: s = extract(f"/home/claude/blertdata/wide/{size}/{r['uuid']}.json.gz")
    except Exception: continue
    rooms += 1; any_ = False
    for t, pi, proto, w, key, name, cat in s['attacks']:
        if 'DINH' not in (D.get(proto, name) or '') or not key or key not in s['npos'] or t not in s['npos'][key]: continue
        any_ = True
        tx, tz = s['npos'][key][t][:2]
        wv = int(key.split(':')[0][1:]) if key.startswith('w') and key[1:2].isdigit() else 0
        live = [(k2, p[t]) for k2, p in s['npos'].items() if t in p and max(abs(p[t][0] - tx), abs(p[t][1] - tz)) <= 2 and (max((h for tt, h in s['hp'].get(k2, []) if tt <= t), default=1) > 0)]
        nb = sum(1 for k2, v in live if v[2] == 2); ns = len(live) - nb
        waves[wv // 5 * 5] += 1; reach[(min(nb, 3), min(ns, 4))] += 1; bigsat[min(nb, 3)] += 1
    specroom += any_
print(f'{rooms} fast rooms, {specroom * 100 // rooms}% spec at all; specs by wave (5s): ' + ', '.join(f'w{k}-{k + 4}:{v}' for k, v in sorted(waves.items())))
tot = sum(bigsat.values())
print('  bigs in reach: ' + ', '.join(f'{k}:{v * 100 // tot}%' for k, v in sorted(bigsat.items())))
print('  (bigs, smalls) in reach, top: ' + ', '.join(f'{k}:{v}' for k, v in reach.most_common(8)))
