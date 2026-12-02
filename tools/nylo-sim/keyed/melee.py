"""melee.py SIZE LOGGLOB: the melee seat's weapons by wave block, Blert's fast quarter (MELEE style) vs ours (seat M),
per room; and for scythe/dinh/thrust, how many nylos lose hitpoints on the tick it lands (Blert: hp drops within 2
tiles of the target 1 tick after the swing; ours: the victims in the trace)."""
import sys, json, re, glob, collections
ARGV = list(sys.argv)
exec(open('/home/claude/work/paths/sweep.py').read().split("files = [] if")[0])
size = int(ARGV[1])
D = {d['protoId']: d['name'] for d in json.load(open('/home/claude/work/replay/attack_definitions.json'))}
def wn(n):
    for k, v in (('DINH', 'Dinh'), ('SCYTHE', 'Scythe'), ('OBLIGATOR_SMASH', 'Smash'), ('OBLIGATOR_THRUST', 'Thrust'), ('SULPHUR', 'Smash'), ('BLOWPIPE', 'Blowpipe'), ('AYAK', 'Tome'), ('TOME', 'Tome'), ('TWISTED', 'Tbow'), ('CLAW', 'Claws'), ('CHIN', 'Chins'), ('BARRAGE', 'Barrage')):
        if k in (n or ''): return v
    return 'other'
BLOCKS = ((1, 10), (11, 20), (21, 26), (27, 31))
def blk(w): return next((i for i, (a, b) in enumerate(BLOCKS) if a <= w <= b), None)
L = json.load(open(f'/home/claude/blertdata/wide/{size}/list.json'))
cut = sorted(r['ticks'] for r in L)[len(L) // 4]
bc = collections.defaultdict(collections.Counter); br = 0; multi = collections.defaultdict(collections.Counter)
for r in L:
    if r['ticks'] > cut: continue
    try: s = extract(f"/home/claude/blertdata/wide/{size}/{r['uuid']}.json.gz")
    except Exception: continue
    if 'MELEE' not in s['styles']: continue
    mi = s['styles'].index('MELEE'); br += 1
    hpat = collections.defaultdict(dict)
    for k, hs in s['hp'].items():
        for t, h in hs: hpat[k][t] = h
    for t, pi, proto, w, key, name, cat in s['attacks']:
        if pi != mi or not key or not key.startswith('w') or not key[1:2].isdigit(): continue
        b = blk(int(key.split(':')[0][1:]))
        if b is None: continue
        wp = wn(D.get(proto, name)); bc[b][wp] += 1
        if wp in ('Scythe', 'Dinh', 'Thrust') and key in s['npos'] and t in s['npos'][key]:
            tx, tz = s['npos'][key][t][:2]; hit = 0
            for k2, p in s['npos'].items():
                if t in p and max(abs(p[t][0] - tx), abs(p[t][1] - tz)) <= 2:
                    before = max((h for tt, h in s['hp'].get(k2, []) if tt <= t), default=None)
                    after = next((h for tt, h in s['hp'].get(k2, []) if t < tt <= t + 2), None)
                    if before is not None and after is not None and after < before: hit += 1
            multi[wp][min(hit, 4)] += 1
oc = collections.defaultdict(collections.Counter); orooms = 0; omulti = collections.defaultdict(collections.Counter)
for f in glob.glob(ARGV[2]):
    txt = open(f, errors='ignore').read()
    orooms += len(set(re.findall(r'^nyloswing (\S+) ', txt, re.M)))
    for m in re.finditer(r'^nyloswing \S+ M (\d+) \d+ \S+ (\w+) .* k(w\d+)\S*$', txt, re.M):
        b = blk(int(m.group(3)[1:]))
        if b is not None: oc[b][m.group(2)] += 1
print(f'melee weapons a room, Blert ({br} fast rooms) / ours ({orooms} rooms):')
for b, (lo, hi) in enumerate(BLOCKS):
    ws = sorted(set(bc[b]) | set(oc[b]), key=lambda w: -bc[b][w])
    print(f'  waves {lo}-{hi}: ' + ', '.join(f'{w} {bc[b][w] / max(1, br):.1f}/{oc[b][w] / max(1, orooms):.1f}' for w in ws if w != 'other'))
for wp, c in multi.items():
    tot = sum(c.values()); print(f'  Blert {wp}: nylos hit a swing ' + ', '.join(f'{k}:{v * 100 // tot}%' for k, v in sorted(c.items())))
