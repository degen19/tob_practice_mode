"""Summarises stall_movement.py's output: casts made mid-walk (stepped on the 2 ticks before), by spell, target kind,
whether they stepped on the cast tick and whether they stepped inside the locked ticks.
python3 stall_movement.py <recordings...> > stalls.json && python3 stall_summary.py stalls.json"""
import collections, json, sys

rows = json.load(open(sys.argv[1]))
counts = collections.Counter()
for x in rows:
    seq = x['seq']
    if not (seq[0] > 0 and seq[1] > 0):
        continue
    target = x['tgt'][1]
    kind = 'walk' if not target else ('player' if 'p' in target else 'npc')
    locked = {'Kit': 2, 'Contact': 7}.get(x['spell'], 3)
    inside = any(seq[3 + j] > 0 for j in range(min(locked - 1, 5)))
    counts[(x['spell'], kind, 'cast-tick step' if seq[2] else 'no cast-tick step', 'stepped inside' if inside else 'held')] += 1
for key in sorted(counts):
    print(*key, counts[key], sep='\t')
