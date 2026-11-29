# ref.py <recorder dir> <out.json>: projectile reference from tob-recorder files.
import json, glob, sys, collections, statistics as st
src = sys.argv[1]; out = sys.argv[2]
groups = collections.defaultdict(list)
names = {}
for f in sorted(glob.glob(src + '/*.jsonl')):
    room = None; seen = set(); last_anim = {}; size = {}; boss_anim = None
    for line in open(f):
        if '"scene"' in line[:30] or '"start"' in line[:30]:
            try: room = json.loads(line).get('room') or room
            except Exception: pass
            continue
        if '"projectile"' not in line and '"anim"' not in line and '"npc_info"' not in line: continue
        o = json.loads(line)
        for e in o.get('ev', []):
            if e.get('e') == 'npc_info':
                size[e['i']] = e.get('size', 1); continue
            if e.get('e') == 'anim':
                a = e.get('actor') or {}
                if 'n' in a:
                    last_anim[a['n']] = (e['cyc'], e['anim'])
                    if size.get(a['n'], 1) >= 3 and e['anim'] != -1: boss_anim = (e['cyc'], e['anim'])
                continue
            if e.get('e') != 'projectile': continue
            to = e.get('to') or e.get('from')
            key = (e['cyc'], e['id'], e['start'], e['end'], tuple(e['from']), tuple(to), json.dumps(e.get('tgt')))
            if key in seen: continue
            seen.add(key)
            s = e.get('srcOn') or {}
            kind = ('player', None) if 'p' in s else (('npc', s.get('id')) if ('n' in s or 'id' in s) else ('tile', None))
            dist = max(abs(e['from'][0] - to[0]), abs(e['from'][1] - to[1])) if e.get('to') else -1
            la = last_anim.get(s.get('n')) if kind[0] == 'npc' else boss_anim
            lead = (la[1], round((e['cyc'] - la[0]) / 30)) if la and e['cyc'] - la[0] <= 300 else None
            groups[(room, e['id'], kind[0], kind[1])].append(
                (e['start'] - e['cyc'], e['end'] - e['start'], dist, tuple(e['h']), e['slope'], e['startPos'], lead))
res = []
for (room, pid, kind, sid), v in groups.items():
    if len(v) < 5: continue
    delay = collections.Counter(x[0] for x in v).most_common(1)[0]
    by_d = collections.defaultdict(list)
    for x in v: by_d[x[2]].append(x[1])
    flight = {d: st.median(fs) for d, fs in sorted(by_d.items()) if len(fs) >= 3}
    h = collections.Counter(x[3] for x in v).most_common(1)[0]
    slope = collections.Counter(x[4] for x in v).most_common(1)[0]
    sp = collections.Counter(x[5] for x in v).most_common(1)[0]
    leads = collections.Counter(x[6] for x in v if x[6]).most_common(3)
    anim_lead = [dict(anim=a, ticks=t, share=round(c / len(v), 2)) for (a, t), c in leads]
    res.append(dict(room=room, projectile=pid, source=kind, source_id=sid, n=len(v),
        delay=delay[0], delay_share=round(delay[1] / len(v), 2), flight_by_dist=flight,
        heights=list(h[0]), heights_share=round(h[1] / len(v), 2), slope=slope[0], start_pos=sp[0], anim_lead=anim_lead))
res.sort(key=lambda r: (str(r['room']), -r['n']))
json.dump(res, open(out, 'w'), indent=1)
print(len(res), 'projectile kinds')
for r in res: print(r['room'], r['projectile'], r['source'], r['source_id'], 'n', r['n'], 'delay', r['delay'], r['delay_share'], 'h', r['heights'], 'slope', r['slope'], 'off', r['start_pos'], 'lead', [(x['anim'], x['ticks'], x['share']) for x in r['anim_lead']], 'flight', dict(list(r['flight_by_dist'].items())[:6]))
