"""extract.py RECORDING.jsonl ROOM OUT.tsv: one room of a tob-recorder raid as a replay script for the server's dev
replay mode (TOB_ROOM_REPLAY, see RoomReplay.kt): the party's tiles each tick (template coordinates; tick 0 is the first
a player stands inside the room) and the room's random choices and boss health, plus OUT_real.json with what the real
boss did, for compare.py. ROOM: Bloat or Xarpus. The recording's owner (SPECTATOR) may be spectating."""
import json, sys

SPECTATOR = 'TM 19'
BLOAT_ID = 8359
BX, BY = 3280, 4432
LOOP = [(x, 8) for x in range(8, 20)] + [(19, y) for y in range(9, 20)] + [(x, 19) for x in range(18, 7, -1)] + [(8, y) for y in range(18, 8, -1)]


def room_ticks(path, room):
    out, cur = [], None
    for line in open(path):
        head = line[:40]
        if '"scene"' in head or '"start"' in head:
            cur = json.loads(line).get('room')
            continue
        if cur == room and '"tick"' in head:
            out.append(json.loads(line))
    return out


def bloat(ticks):
    inroom = lambda x, y: 8 <= x <= 23 and 8 <= y <= 23 and not (13 <= x <= 18 and 13 <= y <= 18)
    t0 = next(d['t'] for d in ticks if any(p['name'] != SPECTATOR and inroom(p['pos'][0] - BX, p['pos'][1] - BY) for p in d['players']))
    players, pos, tiles, bar, downs, death, splats = [], {}, {}, {}, [], None, {}
    last_bar = None
    for d in ticks:
        t = d['t'] - t0
        for p in d['players']:
            if p['name'] == SPECTATOR:
                continue
            if p['name'] not in players:
                players.append(p['name'])
            pos.setdefault(p['name'], {})[t] = (p['pos'][0], p['pos'][1])
        for n in d.get('npcs', []):
            if n.get('id') == BLOAT_ID:
                tiles[t] = (n['pos'][0] - BX, n['pos'][1] - BY)
                if n.get('hp') and n['hp'][1] and n['hp'][0] != last_bar:
                    last_bar = n['hp'][0]
                    bar[t] = round(160 * n['hp'][0] / n['hp'][1])
        for e in d['ev']:
            a = e.get('actor') or {}
            if a.get('id') == BLOAT_ID and e['e'] == 'anim' and e.get('anim') == 8082:
                downs.append(t)
            if a.get('id') == BLOAT_ID and e['e'] == 'hitsplat':
                splats[t] = splats.get(t, 0) + 1
            if a.get('id') == BLOAT_ID and e['e'] == 'death' and death is None:
                death = t
    idx = {xy: i for i, xy in enumerate(LOOP)}
    # direction each tick he moved: +1 anticlockwise along the loop
    step = {}
    for t in sorted(tiles):
        if t - 1 in tiles and tiles[t] != tiles[t - 1] and tiles[t] in idx and tiles[t - 1] in idx:
            delta = (idx[tiles[t]] - idx[tiles[t - 1]]) % len(LOOP)
            step[t] = 1 if delta <= 2 else -1
    start_dir = step.get(0) or next((step[t] for t in sorted(step) if t >= 0), 1)
    turns, last = [], None
    for t in sorted(step):
        if t < 0:
            continue
        if last is not None and step[t] != last:
            turns.append(t)
        last = step[t]
    end = death if death is not None else max(tiles)
    return dict(t0=t0, players=players, pos=pos, tiles=tiles, start=(tiles[0][0], tiles[0][1], start_dir), turns=turns,
                downs=downs, bar=bar, splats=splats, end=end)


XARPUS_IDS = {8338, 8339, 8340, 8341}
XX, XY = 3168, 4385
XCENTRE = (XX + 2, XY + 2)
EXHUMED_LOC = 32743
SPIT_PROJ = 1555
HEAL_PROJ = 1550
SPLAT_GFX = 1556


def gaze_of(ori):
    """His stare's quarter by the way he faces (0 NE, 1 SE, 2 SW, 3 NW; north is 1024, east 1536)."""
    return (2, 3, 0, 1)[(ori % 2048) // 512]


def xarpus(ticks):
    t0 = next(d['t'] for d in ticks if any(n.get('id') == 8339 for n in d.get('npcs', [])))
    players, pos, bar, last_bar = [], {}, {}, None
    exhumed, heals, spits, splats, bounces_from, gazes = [], [], [], [], [], []
    rise = screech = death = None
    last_ori = None
    for d in ticks:
        t = d['t'] - t0
        for p in d['players']:
            if p['name'] == SPECTATOR:
                continue
            if p['name'] not in players:
                players.append(p['name'])
            pos.setdefault(p['name'], {})[t] = (p['pos'][0], p['pos'][1])
        for n in d.get('npcs', []):
            if n.get('id') == 8340:
                if rise is None:
                    rise = t
                if n.get('hp') and n['hp'][1] and n['hp'][0] != last_bar:
                    last_bar = n['hp'][0]
                    bar[t] = round(100 * n['hp'][0] / n['hp'][1])
                if screech is not None and t > screech and n.get('ori') is not None and n['ori'] != last_ori:
                    gazes.append((t, gaze_of(n['ori'])))
                last_ori = n.get('ori')
        for e in d['ev']:
            a = e.get('actor') or {}
            if e['e'] == 'obj_spawn' and e.get('id') == EXHUMED_LOC:
                exhumed.append((t, e['pos'][0] - XX, e['pos'][1] - XY))
            elif e['e'] == 'projectile' and e.get('id') == HEAL_PROJ:
                heals.append((t, e['from'][0] - XX, e['from'][1] - XY))
            elif e['e'] == 'projectile' and e.get('id') == SPIT_PROJ:
                if tuple(e['from'][:2]) == XCENTRE:
                    spits.append((t, e['to'][0] - XX, e['to'][1] - XY))
                else:
                    bounces_from.append((t, e['from'][0] - XX, e['from'][1] - XY))
            elif e['e'] == 'gfx' and e.get('id') == SPLAT_GFX:
                splats.append((t, e['pos'][0] - XX, e['pos'][1] - XY))
            elif e['e'] == 'overhead_text' and a.get('id') == 8340 and screech is None:
                screech = t
            elif e['e'] == 'death' and a.get('id') in XARPUS_IDS and death is None:
                death = t
    # each spit's bounces: those sent from its tile within a few ticks of it
    bounces = []
    for i, (t, x, z) in enumerate(spits):
        nxt = spits[i + 1][0] if i + 1 < len(spits) else t + 99
        bounces.append(sum(1 for (bt, bx, bz) in bounces_from if (bx, bz) == (x, z) and t < bt <= min(nxt + 3, t + 8)))
    # who each spit went at: whoever stood on its tile 2 ticks before it was seen; his turn goes round the party in a
    # fixed order, so a spit two players stood for takes its place in that order from the others
    stood = lambda t, x, z: [i for i, p in enumerate(players) if pos[p].get(t - 2) == (x + XX, z + XY)]
    order = [None] * len(players)
    for n, (t, x, z) in enumerate(s for s in spits if screech is None or s[0] < screech):
        who = stood(t, x, z)
        if len(who) == 1 and order[n % len(players)] is None and who[0] not in order:
            order[n % len(players)] = who[0]
    if None in order:
        order = None
    end = death if death is not None else max(pos[players[0]])
    return dict(t0=t0, order=order, players=players, pos=pos, bar=bar, exhumed=exhumed, heals=heals, rise=rise, spits=spits,
                splats=splats, bounces=bounces, screech=screech, gazes=gazes, death=death, end=end)


def write_xarpus(s, name, out):
    with open(out, 'w') as f:
        f.write(f"meta\tsource\t{name}\nmeta\troom\tXarpus\nmeta\tend\t{s['end'] + 5}\n")
        for i, p in enumerate(s['players']):
            f.write(f"player\t{i}\t{p.replace(' ', '_')}\n")
        for i, p in enumerate(s['players']):
            for t, (x, z) in sorted(s['pos'][p].items()):
                if t >= 0:
                    f.write(f"pos\t{i}\t{t}\t{x}\t{z}\n")
        for n, (t, x, z) in enumerate(s['exhumed']):
            f.write(f"xarpus_exhumed\t{n}\t{x}\t{z}\n")
        for t, v in sorted(s['bar'].items()):
            f.write(f"xarpus_bar\t{t}\t{v}\n")
        for n, (t, q) in enumerate(s['gazes']):
            f.write(f"xarpus_gaze\t{n}\t{q}\n")
        if s['order']:
            f.write("xarpus_order\t" + "\t".join(map(str, s['order'])) + "\n")
        for n, k in enumerate(s['bounces']):
            f.write(f"xarpus_bounces\t{n}\t{k}\n")
    real = {k: s[k] for k in ('exhumed', 'heals', 'rise', 'spits', 'splats', 'bounces', 'screech', 'gazes', 'death')}
    json.dump(dict(source=name, players=s['players'], **real), open(out.replace('.tsv', '_real.json'), 'w'))
    print(f"{name}: {len(s['players'])} players, {len(s['exhumed'])} exhumeds, rise t{s['rise']}, {len(s['spits'])} spits, "
          f"screech t{s['screech']}, {len(s['gazes'])} turns, death t{s['death']}")


if __name__ == '__main__':
    src, room, out = sys.argv[1], sys.argv[2], sys.argv[3]
    ticks = room_ticks(src, room)
    # a solo recording's owner is the player, not a spectator
    if not {p['name'] for d in ticks for p in d.get('players', [])} - {SPECTATOR}:
        SPECTATOR = None
    name = src.split('/')[-1].replace('.jsonl', '') + '_' + room
    if room == 'Xarpus':
        write_xarpus(xarpus(ticks), name, out)
        sys.exit(0)
    s = bloat(ticks)
    with open(out, 'w') as f:
        f.write(f"meta\tsource\t{name}\nmeta\troom\t{room}\nmeta\tend\t{s['end'] + 5}\n")
        for i, p in enumerate(s['players']):
            f.write(f"player\t{i}\t{p.replace(' ', '_')}\n")
        for i, p in enumerate(s['players']):
            for t, (x, z) in sorted(s['pos'][p].items()):
                if t >= 0:
                    f.write(f"pos\t{i}\t{t}\t{x}\t{z}\n")
        f.write("bloat_start\t%d\t%d\t%d\n" % s['start'])
        for t in s['turns']:
            f.write(f"bloat_turn\t{t}\n")
        for t in s['downs']:
            f.write(f"bloat_down\t{t}\n")
        for t, v in sorted(s['splats'].items()):
            if t >= 0:
                f.write(f"bloat_splats\t{t}\t{v}\n")
        for t, v in sorted(s['bar'].items()):
            if t >= 0:
                f.write(f"bloat_bar\t{t}\t{v}\n")
    json.dump(dict(source=name, tiles={str(t): v for t, v in s['tiles'].items() if t >= 0}, downs=s['downs'], turns=s['turns'],
                   end=s['end']), open(out.replace('.tsv', '_real.json'), 'w'))
    print(f"{name}: {len(s['players'])} players, start {s['start']}, turns {s['turns']}, downs {s['downs']}, end t{s['end']}")
