"""wide_fetch.py: Blert's Normal Nylocas rooms at every speed (newest first, paging back by start time), up to TARGET
per scale, gzipped -> /home/claude/blertdata/wide/<scale>/<uuid>.json.gz; a list of what was taken in list<scale>.json."""
import json, subprocess, time, gzip, os, sys, calendar
TARGET = int(sys.argv[1]) if len(sys.argv) > 1 else 600
def get(url):
    for _ in range(4):
        out = subprocess.run(['curl', '-s', '-m', '120', url], capture_output=True, text=True).stdout
        try: return json.loads(out)
        except Exception: time.sleep(20)
    return None
for n in (3, 4, 2, 5, 1):
    d = f'/home/claude/blertdata/wide/{n}'; os.makedirs(d, exist_ok=True)
    have = {f[:-8] for f in os.listdir(d) if f.endswith('.json.gz')}
    before = int(time.time() * 1000); taken = []
    while len(have) < TARGET:
        page = get(f'https://blert.io/api/v1/challenges?type=1&mode=11&scale={n}&limit=100&sort=-startTime&extraFields=splits:42&startTime=le{before}')
        if not page: break
        for c in page:
            t = ((c.get('splits') or {}).get('42') or {})
            if not t.get('ticks') or c['uuid'] in have: continue
            ev = get(f"https://blert.io/api/v1/raids/tob/{c['uuid']}/events?stage=12")
            if not isinstance(ev, list) or not ev: continue
            with gzip.open(f"{d}/{c['uuid']}.json.gz", 'wt') as f: json.dump(ev, f)
            have.add(c['uuid']); taken.append(dict(uuid=c['uuid'], ticks=t['ticks'], start=c['startTime'], party=[p['username'] for p in c.get('party', [])]))
            if len(have) >= TARGET: break
            time.sleep(0.3)
        before = min(calendar.timegm(time.strptime(c['startTime'][:19], '%Y-%m-%dT%H:%M:%S')) * 1000 for c in page) - 1 if isinstance(page[0].get('startTime'), str) else min(c['startTime'] for c in page) - 1
        json.dump(taken, open(f'{d}/list.json', 'w'))
        print(n, len(have), time.strftime('%H:%M'), flush=True)
print('all done', flush=True)
