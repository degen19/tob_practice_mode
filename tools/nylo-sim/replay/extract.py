import gzip
"""extract.py ROOM.json OUT.json: a Blert Nylocas room as a replay script for the server's dev replay mode.

  players   Blert's party, in order, with each one's main style (by attack category)
  wave1     the tick Blert's wave 1 spawned (the server lines its own wave 1 up to it)
  boss      the tick Vasilias spawned
  pos       per player, [tick, x, z] room-local, every tick it's known
  attacks   [tick, player, proto, weapon, key, name, category] - key is the server's nylo key (wave spawns by wave and tile,
            splits by their parent's key and order), name/category from Blert's attack definitions
  hp        per key, [tick, hp] whenever it changes (0 when it dies)
  splits    per split key, its colour (M/R/G)"""
import json, sys
from collections import defaultdict

OX, OY = 3264, 4224
DEFS = {d['protoId']: d for d in json.load(open('/home/claude/work/replay/attack_definitions.json'))}
IDS = {8342: ('M', 0), 8343: ('R', 0), 8344: ('G', 0), 8345: ('M', 1), 8346: ('R', 1), 8347: ('G', 1),
       8348: ('M', 0), 8349: ('R', 0), 8350: ('G', 0), 8351: ('M', 1), 8352: ('R', 1), 8353: ('G', 1)}
STYLE = {0: 'M', 1: 'R', 2: 'G'}


def extract(path):
    ev = json.load(gzip.open(path, 'rt') if path.endswith('.gz') else open(path))
    ev = [e for e in ev if 'tick' in e]
    wave_at = {e['nyloWave']['wave']: e['tick'] for e in ev if e.get('type') == 120}
    boss = min((e['tick'] for e in ev if e.get('type') in (7, 8) and 8354 <= e['npc']['id'] <= 8357), default=None)
    key, parent_of, born_at, kids = {}, {}, {}, defaultdict(list)
    for e in ev:
        if e.get('type') != 7 or e['npc']['id'] not in IDS:
            continue
        rid = e['npc']['roomId']
        ny = e['npc'].get('nylo') or {}
        x, z = e['xCoord'] - OX, e['yCoord'] - OY
        big = ny.get('big', IDS[e['npc']['id']][1] == 1)
        if ny.get('parentRoomId', 0) == 0:
            key[rid] = f"w{ny.get('wave')}:{x}:{z}:{'B' if big else 's'}"
        else:
            parent_of[rid] = ny['parentRoomId']
            kids[ny['parentRoomId']].append((x + z, rid, STYLE.get(ny.get('style'), IDS[e['npc']['id']][0])))
        born_at[rid] = e['tick']
    # where each nylo was last seen alive, and when it died - for splits whose parent Blert lost track of
    last_at, died = {}, {}
    for e in ev:
        if e.get('type') in (7, 8) and e['npc']['id'] in IDS:
            last_at[e['npc']['roomId']] = (e['tick'], e['xCoord'] - OX, e['yCoord'] - OY, IDS[e['npc']['id']][1])
        if e.get('type') == 9:
            died.setdefault(e['npc']['roomId'], e['tick'])
    spawn_xy = {e['npc']['roomId']: (e['tick'], e['xCoord'] - OX, e['yCoord'] - OY) for e in ev if e.get('type') == 7}
    def parent_near(rid, taken):
        t, x, z = spawn_xy[rid]
        best = None
        for b, (lt, bx, bz, big) in last_at.items():
            if not big or b not in key or taken[b] >= 2 or b == rid: continue
            d = died.get(b, lt)
            if not (t - 9 <= d <= t): continue
            gap = max(max(x - (bx + 1), bx - x, 0), max(z - (bz + 1), bz - z, 0))
            if gap <= 1 and (best is None or gap < best[0]): best = (gap, b)
        return best[1] if best else None
    splits = {}
    taken = defaultdict(int)
    children = sorted((spawn_xy[rid][0], rid, p, style) for p, ks in kids.items() for _, rid, style in ks)
    for _ in range(4):
        for t, rid, p, style in children:
            if rid in key: continue
            if p not in key or taken[p] >= 2:
                q = parent_near(rid, taken)
                if q is None: continue
                p = q
            i = taken[p]
            taken[p] += 1
            key[rid] = f"{key[p]}:{i}"
            splits[key[rid]] = style
    players, pos = [], defaultdict(list)
    for e in ev:
        if e.get('type') == 4:
            name = e['player']['name']
            if name not in players:
                players.append(name)
            pos[name].append([e['tick'], e['xCoord'] - OX, e['yCoord'] - OY])
    cats = defaultdict(lambda: defaultdict(int))
    attacks = []
    for e in ev:
        if e.get('type') != 5 or e['player']['name'] not in players:
            continue
        a = e['attack']
        d = DEFS.get(a.get('type'), {})
        rid = (a.get('target') or {}).get('roomId')
        cat = d.get('category', '?')
        cats[e['player']['name']][cat] += 1
        attacks.append([e['tick'], players.index(e['player']['name']), a.get('type'), (a.get('weapon') or {}).get('id'),
                        key.get(rid), d.get('name', '?'), cat])
    npos = defaultdict(dict)
    for e in ev:
        if e.get('type') in (7, 8) and e['npc']['roomId'] in key:
            npos[key[e['npc']['roomId']]][e['tick']] = (e['xCoord'] - OX, e['yCoord'] - OY, 2 if IDS.get(e['npc']['id'], ('', 0))[1] else 1)
    hp = defaultdict(list)
    for e in ev:
        if e.get('type') in (7, 8, 9) and e['npc']['roomId'] in key:
            k = key[e['npc']['roomId']]
            cur = 0 if e.get('type') == 9 else e['npc']['hitpoints'] >> 16
            if not hp[k] or hp[k][-1][1] != cur:
                hp[k].append([e['tick'], cur])
    style = [max(cats[p], key=cats[p].get) if cats[p] else '?' for p in players]
    return dict(source=path.split('/')[-1][:-5], players=players, styles=style, wave1=wave_at.get(1), boss=boss,
                pos={p: pos[p] for p in players}, attacks=attacks, hp=dict(hp), splits=splits, npos=npos)


AOE = {'SCYTHE', 'CHIN_BLACK', 'CHIN_GREY', 'CHIN_RED', 'KODAI_BARRAGE', 'SCEPTRE_BARRAGE', 'UNKNOWN_BARRAGE', 'SANG_BARRAGE',
       'DINHS_SPEC', 'DINHS_BASH', 'GLACIAL_TEMOTLI'}


def ambient(s, claimed):
    """HP drops no player attack explains (thralls, vengeance, recoil): every drop the attacks' damages didn't claim,
    except a nylo's own end when it explodes on its timer (the server's own clock does that)."""
    out = []
    for k, series in s['hp'].items():
        born = series[0][0]
        for (t0, h0), (t1, h1) in zip(series, series[1:]):
            if h1 >= h0 or (k, t1) in claimed: continue
            if h1 == 0 and t1 - born >= 48: continue
            out.append([k, t1, h1])
    return out


def landing(name, cat):
    """Ticks after the attack its hits can land: melee at once, bows and darts 1-2, spells and chins up to 3-4."""
    if name.endswith('_BARRAGE'): return 1, 5
    if cat == 'MELEE': return 0, 2
    if name.startswith('BLOWPIPE') or name.startswith('ASCENSION') or name == 'DART': return 1, 3
    return 1, 4


def near(s, a, victim):
    """Whether [victim] stood in reach of attack [a]'s splash: within 1 tile of the target for a barrage or chins, 2 for
    a scythe, 5 from the player for Dinh's (positions on the attack's tick, or the nearest before it)."""
    t, i, key, name = a[0], a[1], a[4], a[5]
    def at(k):
        p = s['npos'].get(k, {})
        ticks = [x for x in p if x <= t]
        return p[max(ticks)] if ticks else None
    v = at(victim)
    if v is None: return False
    def gap(ax, az, asz, bx, bz, bsz):
        dx = max(bx - (ax + asz - 1), ax - (bx + bsz - 1), 0)
        dz = max(bz - (az + asz - 1), az - (bz + bsz - 1), 0)
        return max(dx, dz)
    if name.startswith('DINHS'):
        me = next((p for tt, *p in reversed(s['pos'][s['players'][i]]) if tt <= t), None)
        return me is not None and gap(me[0], me[1], 1, v[0], v[1], v[2]) <= 5
    c = at(key)
    if c is None: return False
    return gap(c[0], c[1], c[2], v[0], v[1], v[2]) <= (2 if name == 'SCYTHE' else 1)


def damages(s):
    """Each attack's damage: the first unclaimed drop on its nylo in its landing window; a splash weapon's other
    victims are the unclaimed drops on other nylos on that same tick."""
    drops = defaultdict(list)
    for k, series in s['hp'].items():
        for (t0, h0), (t1, h1) in zip(series, series[1:]):
            if h1 < h0: drops[t1].append([k, h0 - h1, False])
    out = []
    claimed = s.setdefault('claimed', set())
    for a in sorted(s['attacks'], key=lambda a: a[0]):
        t, k, name, cat = a[0], a[4], a[5], a[6]
        lo, hi = landing(name, cat)
        dmg, land, aoe = 0, -1, []
        for L in range(t + lo, t + hi + 1):
            hit = next((d for d in drops.get(L, []) if d[0] == k and not d[2]), None)
            if hit:
                hit[2] = True; dmg, land = hit[1], L; claimed.add((k, L)); break
        if land >= 0 and (name in AOE or name.endswith('_BARRAGE') or name.startswith('CHIN_')):
            for d in drops.get(land, []):
                if not d[2] and near(s, a, d[0]): d[2] = True; aoe.append(f"{d[0]}={d[1]}"); claimed.add((d[0], land))
        out.append((a, dmg, land, aoe))
    return out


PILLARS = {'SW': (25, 18), 'NW': (25, 29), 'SE': (36, 18), 'NE': (36, 29)}


def stop_tiles(s):
    """The tile each nylo stopped on beside its pillar, alive (it stood there 4 ticks with hitpoints left)."""
    out = {}
    for k, p in s['npos'].items():
        ts = sorted(p)
        hs = s['hp'].get(k, [])
        hp_at = lambda t: next((h for tt, h in reversed(hs) if tt <= t), 1)
        for i in range(len(ts) - 3):
            if ts[i] - ts[0] >= 3 and all(p[ts[i + j]][:2] == p[ts[i]][:2] for j in range(4)) and all(hp_at(ts[i] + j) > 0 for j in range(4)):
                x, z, size = p[ts[i]]
                if any(max(max(px - (x + size - 1), x - (px + 2), 0), max(pz - (z + size - 1), z - (pz + 2), 0)) == 1 for px, pz in PILLARS.values()):
                    out[k] = (x, z)
                break
    return out


def split_pillars(s):
    """The pillar each split walks to: the one nearest where it first stops moving (Blert's splits pick one at random,
    near enough, not the nearest)."""
    out = {}
    for k in s['splits']:
        p = s['npos'].get(k, {})
        ticks = sorted(p)
        if len(ticks) < 3: continue
        still = next((t for a, t in zip(ticks, ticks[1:]) if p[a][:2] == p[t][:2]), ticks[-1])
        x, z, _ = p[still]
        out[k] = min(PILLARS, key=lambda n: abs(PILLARS[n][0] + 1 - x) + abs(PILLARS[n][1] + 1 - z))
    return out


def chased(s):
    """Who each nylo goes after when it's aggressive: the player it stays closest to over its life (Blert logs no
    nylo's attacks, only Vasilias's)."""
    out = {}
    ppos = [{t: (x, z) for t, x, z in s['pos'][p]} for p in s['players']]
    for k, by_tick in s['npos'].items():
        ticks = sorted(by_tick)[2:]
        if not ticks: continue
        best, idx = None, None
        for i, pp in enumerate(ppos):
            ds = [max(abs(by_tick[t][0] - pp[t][0]), abs(by_tick[t][1] - pp[t][1])) for t in ticks if t in pp]
            if ds and (best is None or sum(ds) / len(ds) < best): best, idx = sum(ds) / len(ds), i
        if idx is not None: out[k] = idx
    return out


def tsv(s, path):
    with open(path, 'w') as f:
        f.write(f"meta\tsource\t{s['source']}\nmeta\twave1\t{s['wave1']}\nmeta\tboss\t{s['boss']}\n")
        for i, (p, st) in enumerate(zip(s['players'], s['styles'])):
            f.write(f"player\t{i}\t{p}\t{st}\n")
        for i, p in enumerate(s['players']):
            for t, x, z in s['pos'][p]:
                f.write(f"pos\t{i}\t{t}\t{x}\t{z}\n")
        rows = damages(s)
        for (t, i, proto, weapon, key, name, cat), dmg, land, aoe in rows:
            if key is not None and t < (s['boss'] or 10 ** 6):
                f.write(f"atk\t{t}\t{i}\t{proto}\t{weapon}\t{key}\t{name}\t{cat}\t{dmg}\t{land}\t{';'.join(aoe)}\n")
        for k, series in s['hp'].items():
            for t, h in series:
                f.write(f"hp\t{k}\t{t}\t{h}\n")
        for k, st in s['splits'].items():
            f.write(f"split\t{k}\t{st}\n")
        for k, (x, z) in stop_tiles(s).items():
            f.write(f"stop\t{k}\t{x}\t{z}\n")
        for k, name in split_pillars(s).items():
            f.write(f"pillar\t{k}\t{name}\n")
        for k, i in chased(s).items():
            f.write(f"aggro\t{k}\t{i}\n")
        for k, t, h in ambient(s, s['claimed']):
            f.write(f"amb\t{k}\t{t}\t{h}\n")


if __name__ == '__main__':
    s = extract(sys.argv[1])
    (tsv if sys.argv[2].endswith('.tsv') else lambda a, b: json.dump(a, open(b, 'w')))(s, sys.argv[2])
    unkeyed = sum(1 for a in s['attacks'] if a[4] is None)
    print(f"{s['source']}: {len(s['players'])} players {s['styles']}, wave1 t{s['wave1']}, boss t{s['boss']}, {len(s['attacks'])} attacks ({unkeyed} unkeyed), {len(s['splits'])} splits")
