"""compare.py ROOM REAL.json REPLAY.log: a replayed room against the real one (extract.py)."""
import json, re, sys
from collections import Counter

room, real, log = sys.argv[1], json.load(open(sys.argv[2])), open(sys.argv[3], errors='ignore').read()
if room == 'Bloat':
    rt = {int(t): tuple(v) for t, v in real['tiles'].items()}
    ours, our_downs = {}, []
    for t, x, y, rest in re.findall(r'bloattrace t(\d+) (\d+),(\d+) walk (.*)', log):
        ours[int(t)] = (int(x), int(y))
        if 'DOWN' in rest:
            our_downs.append(int(t))
    refused = re.findall(r'bloatrule t(\d+) (.*)', log)
    walk = [t for t in ours if t in rt]
    same = sum(1 for t in walk if ours[t] == rt[t])
    first_off = next((t for t in sorted(walk) if ours[t] != rt[t]), None)
    print(f"{real['source']}: Bloat on his real tile {same}/{len(walk)} walking ticks; first off at t{first_off}"
          + (f" (real {rt[first_off]}, ours {ours[first_off]})" if first_off is not None else ''))
    print(f"  downs real {real['downs']}, ours {our_downs}; turns real {real['turns']}")
    for t, why in refused:
        print(f"  t{t}: the real one's {why}")
    offs = Counter(max(abs(ours[t][0] - rt[t][0]), abs(ours[t][1] - rt[t][1])) for t in walk)
    print(f"  tiles off: {dict(sorted(offs.items()))}")
    drift = len(re.findall(r'roomreplay drift', log))
    print(f"  bots off their player's tile by 2+: {drift} bot-ticks")
if room == 'Xarpus':
    ev = {}
    for t, kind, rest in re.findall(r'xartrace t(\d+) (\w+) ?([-\d,]*)', log):
        ev.setdefault(kind, []).append((int(t), tuple(int(v) for v in rest.split(',')) if rest else ()))
    ours = lambda k: ev.get(k, [])
    print(f"{real['source']}: Xarpus, real vs ours (room ticks, tick 0 his wake)")

    def ticks(name, r, o):
        print(f"  {name}: real {r}, ours {o}" + ('' if r == o else '  <- differs'))

    ticks('first exhumed', real['exhumed'][0][0] if real['exhumed'] else None, ours('exhumed')[0][0] if ours('exhumed') else None)
    rg = [t for t, *_ in real['exhumed']]
    og = [t for t, _ in ours('exhumed')]
    print(f"  exhumeds: real {len(rg)} every {sorted(set(b - a for a, b in zip(rg, rg[1:])))}, ours {len(og)} every {sorted(set(b - a for a, b in zip(og, og[1:])))}")
    rh = Counter((t, x, z) for t, x, z in real['heals'])
    oh = Counter((t, *c) for t, c in ours('heal'))
    same = sum((rh & oh).values())
    shift = sum((Counter((t + 1, x, z) for (t, x, z) in oh.elements()) & rh).values())
    print(f"  heals: real {sum(rh.values())}, ours {sum(oh.values())}; same tick and exhumed {same} (ours a tick later {shift})")
    print(f"    real {sorted(rh)}\n    ours {sorted(oh)}")
    ticks('rise', real['rise'], ours('rise')[0][0] if ours('rise') else None)
    rs, os_ = [x for x in real['spits'] if real['screech'] is None or x[0] < real['screech']], ours('spit')
    dt = Counter(o[0] - r[0] for r, o in zip(rs, os_))
    tile = sum(1 for r, o in zip(rs, os_) if (r[1], r[2]) == o[1])
    print(f"  spits: real {len(rs)}, ours {len(os_)}; ours minus real tick {dict(dt)}; on the real tile {tile}/{min(len(rs), len(os_))}")
    for i, (r, o) in enumerate(zip(rs, os_)):
        if (r[1], r[2]) != o[1]:
            print(f"    spit {i} real t{r[0]} {r[1]},{r[2]}  ours t{o[0]} {o[1][0]},{o[1][1]}")
    rsp = Counter((x, z) for t, x, z in real['splats'])
    osp = Counter(c for t, c in ours('splat'))
    print(f"  splats: real {sum(rsp.values())}, ours {sum(osp.values())}, same tiles {sum((rsp & osp).values())}")
    ticks('screech', real['screech'], ours('screech')[0][0] if ours('screech') else None)
    rt = [(t, q) for t, q in real['gazes'] if real['death'] is None or t < real['death']]
    ot = [(t, c[0]) for t, c in ours('turn')]
    print(f"  turns: real {rt}, ours {ot}")
    ticks('death', real['death'], ours('death')[0][0] if ours('death') else None)
    if real['death'] is not None and ours('death'):
        print(f"  after death: real form change +1, gone +4; ours form change +{ours('deathb')[0][0] - ours('death')[0][0] if ours('deathb') else '-'}, gone +{ours('gone')[0][0] - ours('death')[0][0] if ours('gone') else '-'}")
    drift = len(re.findall(r'roomreplay drift', log))
    print(f"  bots off their player's tile by 2+: {drift} bot-ticks")
