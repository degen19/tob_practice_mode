# cmp2.py: server PROJLOG/ANIMLOG (server/<room>.log) against ref.json, per room and projectile.
# Flags each field that differs from the recordings: anim lead (anim id, ticks from it to the send), delay,
# heights, slope, start offset and flight cycles per distance.
import json, glob, collections, statistics as st, re, os, sys
ROOMS = dict(maiden='Maiden', bloat='Bloat', nylo='Nylocas', sote='Sotetseg', xarpus='Xarpus', verzik='Verzik')
ref = json.load(open('ref.json'))
refby = {}
for r in ref:
    k = (r['room'], r['projectile'])
    if k not in refby or r['n'] > refby[k]['n']: refby[k] = r
anyroom = {}
for r in ref:
    if r['projectile'] not in anyroom or r['n'] > anyroom[r['projectile']]['n']: anyroom[r['projectile']] = r
only = sys.argv[1:]
for f in sorted(glob.glob('server/*.log')):
    room = os.path.basename(f)[:-4]
    if only and room not in only: continue
    last = {}; boss = None; srv = collections.defaultdict(list)
    for line in open(f, errors='ignore'):
        if 'ANIMLOG' in line:
            t, slot, nid, size, seq = map(int, line.split('ANIMLOG ')[1].split()[:5])
            last[slot] = (t, seq)
            if size >= 3 and seq != -1: boss = (t, seq)
            continue
        m = re.search(r'PROJLOG (\d+) (-?\d+) (-?\d+) (-?\d+) (-?\d+) (-?\d+) (-?\d+) (-?\d+) (-?\d+) (-?\d+)', line)
        if not m: continue
        t, pid, s0, e0, h0, h1, ang, prog, d, si = map(int, m.groups()[:10])
        la = None
        if si > 0: la = last.get(si - 1) or last.get(si)
        if la is None and si <= 0: la = boss
        if la is None: la = boss
        lead = (la[1], t - la[0]) if la and t - la[0] <= 10 else None
        srv[pid].append((s0, e0 - s0, d, (h0, h1), ang, prog, lead))
    print(f"######## {room}")
    for pid, v in sorted(srv.items(), key=lambda kv: -len(kv[1])):
        r = refby.get((ROOMS[room], pid)) or anyroom.get(pid)
        mc = lambda i: collections.Counter(x[i] for x in v).most_common(1)[0][0]
        delay, h, slope, prog = mc(0), mc(3), mc(4), mc(5)
        leads = collections.Counter(x[6] for x in v if x[6]).most_common(2)
        by_d = collections.defaultdict(list)
        for x in v: by_d[x[2]].append(x[1])
        flight = {d: st.median(fs) for d, fs in sorted(by_d.items())}
        if not r:
            print(f"-- {pid} n={len(v)} not in the recordings (delay {delay} h {h} flight {dict(list(flight.items())[:5])})"); continue
        bad = []
        if delay != r['delay']: bad.append(f"delay {delay}->{r['delay']}")
        if list(h) != r['heights']: bad.append(f"h {list(h)}->{r['heights']}")
        if slope != r['slope']: bad.append(f"slope {slope}->{r['slope']}")
        if prog != r['start_pos']: bad.append(f"off {prog}->{r['start_pos']}")
        fd = [f"d{d}:{fl}->{r['flight_by_dist'][str(d)]}" for d, fl in flight.items()
              if str(d) in r['flight_by_dist'] and abs(fl - r['flight_by_dist'][str(d)]) > 2]
        if fd: bad.append("flight " + " ".join(fd[:6]))
        gl = [(x['anim'], x['ticks']) for x in r.get('anim_lead', []) if x['share'] >= 0.3]
        sl = [l for l, c in leads]
        if gl and sl and sl[0][1] != gl[0][1]: bad.append(f"lead {sl[0]}->{gl[0]}")
        tag = 'OK ' if not bad else 'BAD'
        print(f"{tag} {pid} n={len(v)} ({r['room']} {r['source']} {r['source_id']} n={r['n']}) " + "; ".join(bad))
