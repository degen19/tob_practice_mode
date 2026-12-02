"""follow2.py SIZE SEAT LOGGLOB WLO WHI: a seat's share of Blert's common attacks (40%+ of fast rooms) it makes in the same
wave slot, on the same target label, with the same weapon (tome = Ayak, crossbows = blowpipe off melee), from nyloswing.
Based on gen.py:
 SIZE MINSHARE MAXWAVE: Blert's early-wave attacks as keyed critical entries (nylo_critical.tsv rows).
Fast rooms of SIZE (<= the quarter cut), each seat by Blert's style; an attack belongs to the latest wave spawned by
2 ticks after it, `at` is ticks from that spawn, the target's label is the crew's seqLabel. Rows that at least MINSHARE
of the rooms make (same wave, at, label and weapon, weapons in our kit's names) are printed with the weapon column."""
import sys, json, re, collections
ARGV = list(sys.argv)
exec(open('/home/claude/work/paths/sweep.py').read().split("files = [] if")[0])
size, share = int(ARGV[1]), 0.4
minw, maxw = int(ARGV[4]), int(ARGV[5])
D = {d['protoId']: d['name'] for d in json.load(open('/home/claude/work/replay/attack_definitions.json'))}
SEAT = {'MAGIC': 'G', 'RANGED': 'R', 'MELEE': 'M'}
def weapon(name, seat):
    for k, v in (('AYAK', 'Tome'), ('TOME_SPEC', 'TomeSpec'), ('TOME', 'Tome'), ('BARRAGE', 'Barrage'), ('CHIN', 'Chins'), ('SCYTHE', 'Scythe'),
                 ('DINH', 'Dinh'), ('CLAW', 'Claws'), ('TWISTED', 'Tbow'), ('ASCENSION', 'Crossbows'), ('OBLIGATOR_SMASH', 'Smash'),
                 ('OBLIGATOR_THRUST', 'Thrust'), ('SULPHUR', 'Smash'), ('MACUAHUITL', 'Smash')):
        if k in name: return v
    if 'BLOWPIPE' in name: return 'Blowpipe' if seat == 'M' else 'Crossbows'
    return None
src = open('/home/claude/tob_practice_mode/content/raids/tob-bloat/src/main/kotlin/org/rsmod/content/raids/tob/solo/NyloSolo.kt').read()
waves_src = src[src.index('W(', src.index('val WAVES')):]
SP = {}
for w, chunk in enumerate(re.findall(r'W\(\d+,(.*?)\)\s*,?\s*\n', waves_src)[:31], start=1):
    spawns = re.findall(r'S\("(\w)", (\d+), (\d+), (true|false), "(\w+)", "(\w+)"\)', chunk)
    for lane, x, y, big, rot, tgt in spawns:
        same = [s for s in spawns if s[0] == lane]
        if lane == 'S': slot = '' if len({s[1] for s in same}) < 2 else ('w' if int(x) == min(int(s[1]) for s in same) else 'e')
        else: slot = '' if len({s[2] for s in same}) < 2 else ('n' if int(y) == max(int(s[2]) for s in same) else 's')
        SP[(w, int(x) - 3264 if int(x) > 1000 else int(x), int(y) - 4224 if int(y) > 1000 else int(y), big == 'true')] = (lane, slot, rot[0])
def label(key, slotw, splits):
    p = key.split(':')
    if len(p) == 5: return f"split{splits.get(key, '?')[0]}" if splits.get(key) else None
    w, x, z, big = int(p[0][1:]), int(p[1]), int(p[2]), p[3] == 'B'
    sp = SP.get((w, x, z, big))
    if not sp: return None
    lane, slot, rot = sp
    if w < slotw: return f"old{lane}{'B' if big else 's'}{rot}(-{slotw - w})"
    if w == slotw: return f"w{w}{lane}{slot}{'B' if big else 's'}{rot}"
    return None
L = json.load(open(f'/home/claude/blertdata/wide/{size}/list.json'))
cut = sorted(r['ticks'] for r in L)[len(L) // 4]
cnt = collections.Counter(); rooms = collections.Counter(); tiles = collections.defaultdict(collections.Counter)
for r in L:
    if r['ticks'] > cut: continue
    f = f"/home/claude/blertdata/wide/{size}/{r['uuid']}.json.gz"
    try: s = extract(f)
    except Exception: continue
    import gzip
    spawn = {e['nyloWave']['wave']: e['tick'] for e in json.load(gzip.open(f, 'rt')) if e.get('type') == 120}
    seen = set()
    for st in set(s['styles']): rooms[SEAT.get(st)] += 1
    for t, pi, proto, w, key, name, cat in s['attacks']:
        seat = SEAT.get(s['styles'][pi])
        if not seat or not key: continue
        slotw = max([k for k, v in spawn.items() if v <= t + 2] or [0])
        if slotw < minw or slotw > maxw: continue
        lab = label(key, slotw, s['splits'])
        wp = weapon(D.get(proto, name), seat)
        if not lab or not wp: continue
        k = (seat, slotw, t - spawn[slotw], lab, wp)
        if k in seen: continue
        seen.add(k); cnt[k] += 1
        pos = next(((x, z) for tt, x, z in reversed(s['pos'][s['players'][pi]]) if tt <= t), None)
        if pos: tiles[k][pos] += 1
import glob, os
seatq = ARGV[2]
common = [k for k, v in cnt.items() if k[0] == seatq and v >= 0.4 * rooms[seatq]]
ours = collections.Counter(); orooms = 0
for f in glob.glob(ARGV[3]):
    txt = open(f, errors='ignore').read()
    per = collections.defaultdict(set)
    for m in re.finditer(r'^nyloswing (\S+) (\S) (\d+) \d+ (\S+) (\w+) (-?\d+) ', txt, re.M):
        o, se, w, lab, wp, rel = m.groups()
        if se == seatq: per[o].add((int(w), lab, wp, int(rel)))
    for o, acts in per.items():
        orooms += 1
        for k in common:
            _, w, at, lab, wp = k
            if any(a[0] == w and a[1] == lab and a[2] == wp for a in acts): ours[k] += 1
tb = to = 0
for k in sorted(common, key=lambda k: (k[1], k[2])):
    b = cnt[k] / rooms[seatq]; o = ours[k] / max(1, orooms); tb += b; to += o
    if 'QUIET' not in os.environ: print(f"  w{k[1]:2d} at {k[2]:3d} {k[3]:14s} {k[4]:9s} Blert {b*100:3.0f}%  ours {o*100:3.0f}%")
print(f"{seatq} waves {minw}-{maxw}: {len(common)} attacks, Blert {tb/max(1,len(common))*100:.0f}%, ours {to/max(1,len(common))*100:.0f}% ({orooms} rooms)")
