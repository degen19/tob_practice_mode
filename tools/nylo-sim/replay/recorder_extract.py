"""recorder_extract.py ROOM.jsonl OUT.tsv [OUT_real.json]: a tob-recorder Nylocas room as a replay script for the
server's dev replay mode (TOB_NYLO_REPLAY), puppet style: the bots walk the real players' tiles and attack nothing; the
room spawns each wave on the real room's tick, sets each nylo's hitpoints as they fell (amb lines), gives splits their
real colour and pillar, and sends each aggressive nylo after the player it went for. The nylos' own walking and bites are
the server's. OUT_real.json keeps the real room's nylo tiles and pillar health per tick, keyed as the server keys them,
for compare_replay.py.

The recording's owner may be a spectator (SPECTATOR, default "TM 19"): left out of the party."""
import json, sys
from collections import defaultdict

OX, OY = 3264, 4224
SMALL = {8342, 8343, 8344, 8348, 8349, 8350}
BIG = {8345, 8346, 8347, 8351, 8352, 8353}
NYLO = SMALL | BIG
COLOUR = {8342: 'M', 8343: 'R', 8344: 'G', 8345: 'M', 8346: 'R', 8347: 'G',
          8348: 'M', 8349: 'R', 8350: 'G', 8351: 'M', 8352: 'R', 8353: 'G'}
PILLAR_NPC = 8358
PILLARS = {'SW': (25, 18), 'NW': (25, 29), 'SE': (36, 18), 'NE': (36, 29)}
LANE_TILES = {(46, 25), (46, 24), (45, 24), (32, 9), (31, 9), (17, 24), (17, 25), (16, 24)}
SPECTATOR = 'TM 19'
# the server's normal-mode hitpoints for a party of one to five (NyloSolo.SMALL_HP / BIG_HP)
SMALL_HP = [8, 8, 8, 9, 11]
BIG_HP = [16, 16, 16, 19, 22]


def rooms(path):
    """Every Nylocas room in the file: its tick records."""
    out, cur, room = [], None, None
    for line in open(path):
        head = line[:40]
        if '"scene"' in head:
            room = json.loads(line).get('room')
            if room == 'Nylocas':
                cur = []
                out.append(cur)
            else:
                cur = None
            continue
        if '"start"' in head:
            room = json.loads(line).get('room')
            if room == 'Nylocas':
                cur = []
                out.append(cur)
            continue
        if '"tick"' in head and cur is not None:
            cur.append(json.loads(line))
    return out


def inside_from(ticks):
    """The first tick a player stands inside the barrier (room-local z 30 or less): the replay's tick 0, so the bots
    start on their players' first tiles inside."""
    for d in ticks:
        for p in d.get('players', []):
            if p['name'] != SPECTATOR and p['pos'][1] - OY <= 30:
                return d['t']
    return ticks[0]['t']


def extract(ticks, source):
    t0 = inside_from(ticks)
    ticks = [d for d in ticks if d['t'] >= t0]
    rel = lambda t: t - t0
    players, pos = [], defaultdict(dict)
    spawn = {}            # npc index -> (tick, x, z, big, id)
    npos = defaultdict(dict)
    died, gone = {}, {}
    hits = defaultdict(list)  # npc index -> [(tick, amt)]
    pillar_hp = defaultdict(dict)
    for d in ticks:
        t = rel(d['t'])
        for p in d.get('players', []):
            if p['name'] == SPECTATOR:
                continue
            if p['name'] not in players:
                players.append(p['name'])
            pos[p['name']][t] = (p['pos'][0] - OX, p['pos'][1] - OY)
        for n in d.get('npcs', []):
            if n.get('id') in NYLO and n.get('i') in spawn and not n.get('dead'):
                npos[n['i']][t] = (n['pos'][0] - OX, n['pos'][1] - OY)
            if n.get('id') == PILLAR_NPC and n.get('hp') and n['hp'][1] > 0:
                k = min(PILLARS, key=lambda k: abs(PILLARS[k][0] - (n['pos'][0] - OX)) + abs(PILLARS[k][1] - (n['pos'][1] - OY)))
                pillar_hp[k][t] = round(100 * n['hp'][0] / n['hp'][1])
        for e in d.get('ev', []):
            if e['e'] == 'npc_spawn' and e['id'] in NYLO:
                spawn[e['i']] = (t, e['pos'][0] - OX, e['pos'][1] - OY, e['id'] in BIG, e['id'])
                npos[e['i']][t] = (e['pos'][0] - OX, e['pos'][1] - OY)
            elif e['e'] == 'npc_despawn' and e.get('i') in spawn:
                gone.setdefault(e['i'], t)
            elif e['e'] == 'death' and isinstance(e.get('actor'), dict) and e['actor'].get('n') in spawn:
                died.setdefault(e['actor']['n'], t)
            elif e['e'] == 'hitsplat' and isinstance(e.get('actor'), dict) and e['actor'].get('n') in spawn and e.get('amt', 0) > 0:
                hits[e['actor']['n']].append((t, e['amt']))
    size = max(1, min(5, len(players)))
    # waves: lane spawns, a new wave each tick that has them
    key, wave_at, wave = {}, {}, 0
    by_tick = defaultdict(list)
    for i, (t, x, z, big, nid) in spawn.items():
        if (x, z) in LANE_TILES and (t not in by_tick or True):
            by_tick[t].append(i)
    lane = lambda x, z: 'E' if x >= 45 else ('S' if z == 9 else 'W')
    # a wave comes down at least two lanes at once; a big's splits landing on a lane mouth come down one
    lane_ticks = sorted(t for t, ids in by_tick.items() if len({lane(spawn[i][1], spawn[i][2]) for i in ids}) >= 2)
    last = -10
    for t in lane_ticks:
        # a lane spawn more than a tick after the previous one starts a new wave (a split at a lane mouth never does:
        # splits come out where their big died, and a big dies on the lane only rarely)
        if t - last >= 3:
            wave += 1
            wave_at[wave] = t
        last = t
        for i in by_tick[t]:
            _, x, z, big, _ = spawn[i]
            key[i] = f"w{wave}:{x}:{z}:{'B' if big else 's'}"
    # splits: two smalls appearing within a tile of a big that died (or ran out) in the 9 ticks before
    bigs_end = {i: died.get(i, gone.get(i)) for i, s in spawn.items() if s[3]}
    taken = defaultdict(int)
    splits, parent = {}, {}
    children = sorted((t, i) for i, (t, x, z, big, nid) in spawn.items() if i not in key and not big)
    for reach in (3, 3, 6):
        for t, i in children:
            if i in key or i in parent:
                continue
            _, x, z, _, nid = spawn[i]
            best = None
            for b, end in bigs_end.items():
                if b not in key or taken[b] >= 2 or end is None or not (t - 9 <= end <= t):
                    continue
                last_tick = max((tt for tt in npos[b] if tt <= end), default=None)
                if last_tick is None:
                    continue
                bx, bz = npos[b][last_tick]
                gap = max(abs(x - bx), abs(z - bz), abs(x - (bx + 1)) if False else 0)
                score = gap + abs(t - end - 6.5)
                if gap <= reach and (best is None or score < best[0]):
                    best = (score, b)
            if best is None:
                continue
            b = best[1]
            taken[b] += 1
            parent[i] = b
    for b in set(parent.values()):
        kids = sorted((spawn[i][1] + spawn[i][2], i) for i, q in parent.items() if q == b)
        for idx, (_, i) in enumerate(kids[:2]):
            key[i] = f"{key[b]}:{idx}"
            splits[key[i]] = COLOUR[spawn[i][4]]
    # hitpoints as they fell
    hp, amb = defaultdict(list), []
    for i, k in key.items():
        t0n, _, _, big, _ = spawn[i]
        h = (BIG_HP if big else SMALL_HP)[size - 1]
        hp[k].append((t0n, h))
        for t, amt in sorted(hits[i]):
            nh = max(0, h - amt)
            if nh < h:
                h = nh
                hp[k].append((t, h))
                amb.append((k, t, h))
        end = died.get(i)
        if end is not None and h > 0 and end - t0n < 48:
            hp[k].append((end, 0))
            amb.append((k, end, 0))
    # who each nylo went for: the player it stayed closest to after its first two ticks
    chase = {}
    for i, k in key.items():
        ts = sorted(npos[i])[2:]
        best = None
        for pi, p in enumerate(players):
            ds = [max(abs(npos[i][t][0] - pos[p][t][0]), abs(npos[i][t][1] - pos[p][t][1])) for t in ts if t in pos[p]]
            if ds and (best is None or sum(ds) / len(ds) < best[0]):
                best = (sum(ds) / len(ds), pi)
        if best:
            chase[k] = best[1]
    # where each split went: the pillar it first stood still beside (it bit there), else the one nearest its last tile
    def beside(x, z):
        for n, (px, pz) in PILLARS.items():
            if max(max(px - x, x - (px + 2), 0), max(pz - z, z - (pz + 2), 0)) == 1:
                return n
        return None
    split_pillar = {}
    for i, k in key.items():
        if k not in splits:
            continue
        ts = sorted(npos[i])
        if len(ts) < 3:
            continue
        hit = next((beside(*npos[i][b]) for a, b in zip(ts, ts[1:]) if npos[i][a] == npos[i][b] and beside(*npos[i][b])), None)
        x, z = npos[i][ts[-1]]
        split_pillar[k] = hit or min(PILLARS, key=lambda n: abs(PILLARS[n][0] + 1 - x) + abs(PILLARS[n][1] + 1 - z))
    real = dict(
        source=source, size=size, players=players, wave_at=wave_at,
        nylos={k: {str(t): list(xz) for t, xz in npos[i].items()} for i, k in key.items()},
        born={k: spawn[i][0] for i, k in key.items()},
        died={k: died.get(i, gone.get(i)) for i, k in key.items()},
        pillars={k: {str(t): v for t, v in s.items()} for k, s in pillar_hp.items()},
        unkeyed=sum(1 for i in spawn if i not in key),
    )
    return dict(players=players, pos=pos, wave_at=wave_at, hp=hp, amb=amb, splits=splits, chase=chase,
                split_pillar=split_pillar, real=real)


def tsv(s, path, source):
    with open(path, 'w') as f:
        f.write(f"meta\tsource\t{source}\nmeta\twave1\t{s['wave_at'].get(1)}\nmeta\tboss\t-1\n")
        for i, p in enumerate(s['players']):
            f.write(f"player\t{i}\t{p.replace(' ', '_')}\tMIXED\n")
        for i, p in enumerate(s['players']):
            for t, (x, z) in sorted(s['pos'][p].items()):
                f.write(f"pos\t{i}\t{t}\t{x}\t{z}\n")
        for n, t in sorted(s['wave_at'].items()):
            f.write(f"wave\t{n}\t{t}\n")
        for k, series in s['hp'].items():
            for t, h in series:
                f.write(f"hp\t{k}\t{t}\t{h}\n")
        for k, t, h in s['amb']:
            f.write(f"amb\t{k}\t{t}\t{h}\n")
        for k, c in s['splits'].items():
            f.write(f"split\t{k}\t{c}\n")
        for k, p in s['split_pillar'].items():
            f.write(f"pillar\t{k}\t{p}\n")
        for k, i in s['chase'].items():
            f.write(f"aggro\t{k}\t{i}\n")


if __name__ == '__main__':
    src = sys.argv[1]
    found = [r for r in rooms(src) if len(r) > 60]
    for n, ticks in enumerate(found):
        name = src.split('/')[-1].replace('.jsonl', '') + (f"_{n}" if len(found) > 1 else '')
        s = extract(ticks, name)
        out = sys.argv[2] if len(found) == 1 else sys.argv[2].replace('.tsv', f'_{n}.tsv')
        tsv(s, out, name)
        realp = (sys.argv[3] if len(sys.argv) > 3 else out.replace('.tsv', '_real.json'))
        json.dump(s['real'], open(realp, 'w'))
        print(f"{name}: {len(s['players'])} players, {len(s['wave_at'])} waves, {len(s['real']['nylos'])} nylos keyed "
              f"({s['real']['unkeyed']} not), {len(s['splits'])} splits, {len(s['amb'])} hp changes -> {out}")
