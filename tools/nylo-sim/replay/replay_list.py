"""replay_list.py: for each scale, Blert's Normal Nylocas rooms in each of the 4 fastest boss-spawn times (accurate
splits), with their parties -> /home/claude/blertdata/replay/list<scale>.json  {ticks: [room...]}"""
import json, subprocess, sys, time, collections
def get(url):
    for _ in range(4):
        out = subprocess.run(['curl', '-s', '-m', '90', url], capture_output=True, text=True).stdout
        try: return json.loads(out)
        except Exception: time.sleep(20)
    return []
for n in (1, 2, 3, 4, 5):
    fastest = {1: [396, 400, 404, 408], 2: [308, 312, 316, 320], 3: [284, 288, 292, 296], 4: [280, 284, 288, 292], 5: [276, 280, 284, 288]}[n]
    found = {}
    for t in fastest:
        rooms = get(f'https://blert.io/api/v1/challenges?type=1&mode=11&scale={n}&limit=100&sort=-startTime&extraFields=splits:42&split:42={t}')
        rooms = [r for r in rooms if r['splits'].get('42', {}).get('accurate') and r['splits']['42']['ticks'] == t]
        found[t] = [dict(uuid=r['uuid'], start=r['startTime'], party=[p['username'] for p in r['party']]) for r in rooms]
        time.sleep(1)
    json.dump(found, open(f'/home/claude/blertdata/replay/list{n}.json', 'w'))
    print(n, {t: len(v) for t, v in found.items()}, flush=True)
