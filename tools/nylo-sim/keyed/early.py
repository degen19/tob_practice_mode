"""early.py SIZE SEAT STYLE LOGGLOB [MAXTICKS]: a seat's attacks in waves 1-10 against Blert's. Blert: the fast rooms
of that size (<= MAXTICKS), the player of STYLE; every (tick, weapon, target) that at least 40% of those rooms make.
Ours: how often the bot's seat makes the same attack within a tick, from the crew's nyloswing trace."""
import sys, glob, json, gzip, re, collections
ARGV = list(sys.argv)
exec(open('/home/claude/work/paths/sweep.py').read().split("files = [] if")[0])
D = {d['protoId']: d['name'] for d in json.load(open('/home/claude/work/replay/attack_definitions.json'))}
size, seat, style, logs = int(ARGV[1]), ARGV[2], ARGV[3], ARGV[4]
maxt = int(ARGV[5]) if len(ARGV) > 5 else 300
def wname(n):
    n = n or ''
    for k, v in (('AYAK', 'Ayak'), ('BARRAGE', 'Barrage'), ('TOME_SPEC', 'TomeSpec'), ('TOME', 'Tome'), ('CHIN', 'Chins'), ('SCYTHE', 'Scythe'),
                 ('DINH', 'Dinh'), ('CLAW', 'Claws'), ('TWISTED', 'Tbow'), ('ASCENSION', 'Crossbows'), ('CROSSBOW', 'Crossbows'), ('OBLIGATOR', 'Smash'), ('SULPHUR', 'Blades'), ('BLOWPIPE', 'Blowpipe'), ('SHADOW', 'Shadow')):
        if k in n: return v
    return n
L = json.load(open(f'/home/claude/blertdata/wide/{size}/list.json'))
fast = [r['uuid'] for r in L if r['ticks'] <= maxt]
blert = collections.Counter(); rooms = 0
for u in fast:
    try: s = extract(f'/home/claude/blertdata/wide/{size}/{u}.json.gz')
    except Exception: continue
    if style not in s['styles']: continue
    i = s['styles'].index(style); rooms += 1; seen = set()
    for t, pi, proto, weapon, key, name, cat in s['attacks']:
        if pi != i or key is None: continue
        w = int(key.split(':')[0][1:]) if key.startswith('w') and key[1:2].isdigit() else 99
        if w > 10: continue
        seen.add((t, wname(D.get(proto, name)), key))
    blert.update(seen)
SAME = {'Ayak': ('Ayak', 'Tome'), 'Tome': ('Ayak', 'Tome'), 'Blowpipe': ('Blowpipe', 'Crossbows'), 'Crossbows': ('Blowpipe', 'Crossbows')} if 'LOOSE' in __import__('os').environ else {}
common = sorted((k for k, v in blert.items() if v >= 0.4 * rooms), key=lambda k: k[0])
ours = collections.Counter(); orooms = 0
for f in glob.glob(logs):
    txt = open(f, errors='ignore').read()
    owners = set(re.findall(r'^nyloswing (\S+) ', txt, re.M))
    per = collections.defaultdict(set)
    for m in re.finditer(r'^nyloswing (\S+) (\S) .*? (\w+) \d+ \d+,\d+ (?:\S+ )?t(\d+) k(\S+)', txt, re.M):
        o, se, wpn, t, key = m.groups()
        if se == seat: per[o].add((int(t), wpn, key))
    for o in owners:
        orooms += 1
        for k in common:
            if any((t, w2, k[2]) in per[o] for t in (k[0] - 1, k[0], k[0] + 1) for w2 in SAME.get(k[1], (k[1],))): ours[k] += 1
print(f'Blert: {rooms} {style} players in rooms <= {maxt} ticks; ours: {orooms} rooms')
tot_b = tot_o = 0
for k in common:
    b = blert[k] / rooms; o = ours[k] / max(1, orooms); tot_b += b; tot_o += o
    print(f'  t{k[0]:3d} {k[1]:9s} {k[2]:16s} Blert {b * 100:3.0f}%  ours {o * 100:3.0f}%')
print(f'average: Blert {tot_b / max(1, len(common)) * 100:.0f}%, ours {tot_o / max(1, len(common)) * 100:.0f}%')
