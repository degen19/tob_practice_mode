"""room.py DIR: the tob-recorder's Nylocas rooms, whole-room. Per room: party size, wave spawns (nylo spawns on the
lane tiles, one wave per spawn tick), each pillar's health bar at waves 10/14/20/25/31 and at the end, pillars that
fell, live nylo-ticks beside pillars per wave. Per bite (a nylo's bite animation beside a pillar): the bar's drop over
the bite's 3-tick window when it is the pillar's only bite then, for the per-bite damage spread.
Writes pillar_rooms.json for the comparison with our recordings."""
import json, glob, sys, collections
NYLO = set(range(8342, 8354)); BIG = {8345, 8346, 8347, 8351, 8352, 8353}; BITES = {8004, 7990, 8001}
LANES = {(17, 24), (17, 25), (46, 24), (46, 25), (31, 9), (32, 9), (45, 24), (16, 24)}
MARKS = (10, 14, 20, 25, 31)
def loc(p): return (p[0] - 3264, p[1] - 4224)
def gap(x, z, s, p): return max(max(p[0] - (x + s - 1), x - (p[0] + 2), 0), max(p[1] - (z + s - 1), z - (p[1] + 2), 0))
rooms = []; single = collections.defaultdict(list)
for f in sorted(glob.glob(sys.argv[1] + '/*.jsonl')):
    cur = None
    def close():
        if cur and cur['ticks'] > 50: rooms.append(cur)
    lines = open(f)
    for l in lines:
        if '"tick"' not in l[:40]: continue
        d = json.loads(l)
        npcs = d.get('npcs', [])
        pil = {n['i']: n for n in npcs if n.get('id') == 8358}
        if not pil:
            if cur: close(); cur = None
            continue
        if cur is None:
            cur = dict(file=f, party=set(), ticks=0, wave=0, spawnticks=[], hp={}, marks={}, falls=0, near=collections.Counter(), seen=set(), lastbite={}, bites=[])
        t = d['t']; cur['ticks'] += 1
        for p in d.get('players', []): cur['party'].add(p.get('name'))
        spawned = [e for e in d.get('ev', []) if e.get('e') == 'npc_spawn' and e.get('id') in NYLO and loc(e['pos']) in LANES]
        if spawned and (not cur['spawnticks'] or t - cur['spawnticks'][-1] >= 3):
            cur['spawnticks'].append(t); cur['wave'] = len(cur['spawnticks'])
            if cur['wave'] in MARKS: cur['marks'][cur['wave']] = dict(cur['hp'])
        for i, p in pil.items():
            hp = p.get('hp')
            if hp and hp[1] > 0 and hp[0] >= 0:
                key = tuple(p['pos'][:2])
                cur['hp'][key] = hp[0] * 100 / hp[1]; cur['seen'].add(key)
        nylos = [n for n in npcs if n.get('id') in NYLO and (n.get('hp') or [1, 1])[0] != 0]
        near_pillar = {}
        for n in nylos:
            x, z = loc(n['pos']); s = 2 if n['id'] in BIG else 1
            for p in pil.values():
                if gap(x, z, s, loc(p['pos'])) == 1: near_pillar[n['i']] = tuple(p['pos'][:2]); cur['near'][cur['wave']] += 1
        for e in d.get('ev', []):
            if e.get('e') == 'anim' and isinstance(e.get('actor'), dict) and e['actor'].get('n') in near_pillar and e['anim'] in BITES:
                cur['bites'].append((t, near_pillar[e['actor']['n']], dict(cur['hp'])))
    close()
out = []
for r in rooms:
    n = len(r['party']); end = dict(r['hp'])
    fell = len(r['seen']) - len(end) if False else sum(1 for k in r['seen'] if r['hp'].get(k, 0) <= 0)
    out.append(dict(file=r['file'].split('/')[-1], party=n, waves=r['wave'], marks={w: sorted(v.values()) for w, v in r['marks'].items()}, end=sorted(end.values()), near=dict(r['near'])))
json.dump(out, open('/home/claude/work/pillar/pillar_rooms.json', 'w'))
c = collections.Counter((r['party'], r['waves'] >= 28) for r in out)
print('rooms by party (reaching wave 28+):', sorted(c.items()))
