"""gen2.py SIZE SHARE WHI WLO DIR: gen.py for any size, on a room directory (DIR/list.json + <uuid>.json.gz, all rooms
used), seats by tools/nylo-sim/scales.py's rule (two of a style: the more westerly one first - G/F in 4s, GW/GE and
MW/ME in 5s). Was gen.py:
 SIZE MINSHARE MAXWAVE: Blert's early-wave attacks as keyed critical entries (nylo_critical.tsv rows).
Fast rooms of SIZE (<= the quarter cut), each seat by Blert's style; an attack belongs to the latest wave spawned by
2 ticks after it, `at` is ticks from that spawn, the target's label is the crew's seqLabel. Rows that at least MINSHARE
of the rooms make (same wave, at, label and weapon, weapons in our kit's names) are printed with the weapon column."""
import sys, json, re, collections
ARGV = list(sys.argv)
exec(open('/home/claude/work/paths/sweep.py').read().split("files = [] if")[0])
size, share, maxw = int(ARGV[1]), float(ARGV[2]), int(ARGV[3])
minw = int(ARGV[4]) if len(ARGV) > 4 else 1
DIR = ARGV[5]
D = {d['protoId']: d['name'] for d in json.load(open('/home/claude/work/replay/attack_definitions.json'))}
SEAT = {'MAGIC': 'G', 'RANGED': 'R', 'MELEE': 'M'}
ROLES = {2: ['G', 'R'], 3: ['G', 'R', 'M'], 4: ['G', 'R', 'M', 'F'], 5: ['GE', 'GW', 'R', 'ME', 'MW']}
def seats(s, n):
    by = {}
    for i, stl in enumerate(s['styles']):
        xs = [x for t, x, z in s['pos'][s['players'][i]]]
        by.setdefault(SEAT.get(stl), []).append((sum(xs) / len(xs) if xs else 32, i))
    for v in by.values(): v.sort()
    g, r, m = by.get('G', []), by.get('R', []), by.get('M', [])
    if n == 4 and len(g) == 2 and len(r) == 1 and len(m) == 1: return {g[0][1]: 'G', g[1][1]: 'F', r[0][1]: 'R', m[0][1]: 'M'}
    if n == 5 and len(g) == 2 and len(r) == 1 and len(m) == 2: return {g[0][1]: 'GW', g[1][1]: 'GE', r[0][1]: 'R', m[0][1]: 'MW', m[1][1]: 'ME'}
    if n in (2, 3) and all(len(by.get(k, [])) == 1 for k in ROLES[n]): return {by[k][0][1]: k for k in ROLES[n]}
    return None
def weapon(name, seat):
    for k, v in (('AYAK', 'Tome'), ('TOME_SPEC', 'TomeSpec'), ('TOME', 'Tome'), ('BARRAGE', 'Barrage'), ('CHIN', 'Chins'), ('SCYTHE', 'Scythe'),
                 ('DINH', 'Dinh'), ('CLAW', 'Claws'), ('TWISTED', 'Tbow'), ('ASCENSION', 'Crossbows'), ('OBLIGATOR_SMASH', 'Smash'),
                 ('OBLIGATOR_THRUST', 'Thrust'), ('SULPHUR', 'Smash'), ('MACUAHUITL', 'Smash')):
        if k in name: return v
    if 'BLOWPIPE' in name: return 'Blowpipe' if seat in ('M', 'ME', 'MW') else 'Crossbows'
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
L = json.load(open(f'{DIR}/list.json'))
cut = 10 ** 6
cnt = collections.Counter(); rooms = collections.Counter(); tiles = collections.defaultdict(collections.Counter)
for r in L:
    if r['ticks'] > cut: continue
    f = f"{DIR}/{r['uuid']}.json.gz"
    try: s = extract(f)
    except Exception: continue
    import gzip
    spawn = {e['nyloWave']['wave']: e['tick'] for e in json.load(gzip.open(f, 'rt')) if e.get('type') == 120}
    seen = set()
    seat_of = seats(s, size)
    if not seat_of: continue
    for st in seat_of.values(): rooms[st] += 1
    for t, pi, proto, w, key, name, cat in s['attacks']:
        seat = seat_of.get(pi)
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
seatq = ARGV[6]
common = [k for k, v in cnt.items() if k[0] == seatq and v >= 0.4 * rooms[seatq]]
ours = collections.Counter(); orooms = 0
for f in glob.glob(ARGV[7]):
    txt = open(f, errors='ignore').read()
    per = collections.defaultdict(set)
    owners = set(re.findall(r'^nyloswing (\S+) ', txt, re.M))
    for m in re.finditer(r'^nyloswing (\S+) (\S+) (\d+) \d+ (\S+) (\w+) (-?\d+) ', txt, re.M):
        o, se, w, lab, wp, rel = m.groups()
        if se == seatq: per[o].add((int(w), lab, wp))
    for o in owners:
        orooms += 1
        for k in common:
            _, w, at, lab, wp = k
            if (w, lab, wp) in per[o]: ours[k] += 1
tb = to = 0
for k in common:
    tb += cnt[k] / rooms[seatq]; to += ours[k] / max(1, orooms)
print(f"{seatq} waves {minw}-{maxw}: {len(common)} attacks, Blert {tb/max(1,len(common))*100:.0f}%, ours {to/max(1,len(common))*100:.0f}% ({orooms} rooms)")
