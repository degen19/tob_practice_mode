"""elite_fetch.py SCALE MAXTICKS N: Blert's Normal Nylocas rooms of SCALE finishing within MAXTICKS, newest first, up to N,
to /home/claude/blertdata/elite/<scale>/<uuid>.json.gz with list.json."""
import json, subprocess, time, gzip, os, sys, calendar
n, mx, want = int(sys.argv[1]), int(sys.argv[2]), int(sys.argv[3])
def get(url):
    for _ in range(4):
        out = subprocess.run(['curl', '-s', '-m', '120', url], capture_output=True, text=True).stdout
        try: return json.loads(out)
        except Exception: time.sleep(15)
    return None
d = f'/home/claude/blertdata/elite/{n}'; os.makedirs(d, exist_ok=True)
lst = json.load(open(f'{d}/list.json')) if os.path.exists(f'{d}/list.json') else []
have = {r['uuid'] for r in lst}; before = int(time.time() * 1000)
while len(have) < want:
    page = get(f'https://blert.io/api/v1/challenges?type=1&mode=11&scale={n}&limit=100&sort=-startTime&extraFields=splits:42&split:42=le{mx}&startTime=le{before}')
    if not page: break
    for c in page:
        t = ((c.get('splits') or {}).get('42') or {}).get('ticks')
        if not t or c['uuid'] in have: continue
        ev = get(f"https://blert.io/api/v1/raids/tob/{c['uuid']}/events?stage=12")
        if not isinstance(ev, list) or not ev: continue
        with gzip.open(f"{d}/{c['uuid']}.json.gz", 'wt') as f: json.dump(ev, f)
        have.add(c['uuid']); lst.append(dict(uuid=c['uuid'], ticks=t, start=c['startTime'], party=[p['username'] for p in c.get('party', [])]))
        if len(have) >= want: break
        time.sleep(0.3)
    json.dump(lst, open(f'{d}/list.json', 'w'))
    before = min(calendar.timegm(time.strptime(c['startTime'][:19], '%Y-%m-%dT%H:%M:%S')) * 1000 for c in page) - 1
    print(n, len(have), flush=True)
    if len(page) < 100: break
print('done', n, len(have))
