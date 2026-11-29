"""server_seq.py <log> <out.json> [first=4]: the server bots' traced swings (nyloswing) as sim_seq.js's JSON."""
import json, sys
from collections import defaultdict
FIRST = int(sys.argv[3]) if len(sys.argv) > 3 else 4
rows = defaultdict(lambda: defaultdict(lambda: defaultdict(list)))
for line in open(sys.argv[1], errors='ignore'):
    if not line.startswith('nyloswing '):
        continue
    _, room, seat, wave, k, label, weapon, at = line.split()
    if int(wave) < 20:
        continue
    r = rows[seat][wave][room]
    if len(r) < FIRST:
        r.append(f'{label}:{weapon}@{int(at):+d}')
json.dump({s: {w: list(rs.values()) for w, rs in ws.items()} for s, ws in rows.items()}, open(sys.argv[2], 'w'))
print({s: len(ws.get('25', {})) for s, ws in rows.items()})
