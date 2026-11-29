"""critcheck.py <scale> <server trace>: for each of Blert's critical attacks (nylo_critical.tsv), how often the bots'
seat hit that target in that slot (attack numbers from the trace are after the swing, so slot = k - 1), and of those,
how often from within a tile of Blert's tile. Blert's own rate is the agreement it was picked at."""
import sys
from collections import defaultdict
n = sys.argv[1]
crit = [l.rstrip('\n').split('\t') for l in open('/home/claude/tob_practice_mode/content/raids/tob-bloat/src/main/resources/tob/nylo_critical.tsv') if not l.startswith('#')]
crit = [c for c in crit if c[0] == n]
sw = defaultdict(dict); rooms = set()
for l in open(sys.argv[2], errors='ignore'):
    if not l.startswith('nyloswing '): continue
    f = l.split(); rooms.add(f[1])
    sw[(f[1], f[2], int(f[3]))].setdefault(int(f[4]), (f[5], tuple(map(int, f[8].split(',')))))
seats = defaultdict(lambda: [0, 0, 0])
for size, seat, wave, k, label, at, x, y in crit:
    for r in rooms:
        got = sw.get((r, seat, int(wave)), {}).get(int(k))
        s = seats[seat]; s[0] += 1
        if got and got[0] == label:
            s[1] += 1
            if max(abs(got[1][0] - int(x)), abs(got[1][1] - int(y))) <= 1: s[2] += 1
for seat, (tot, hit, tile) in sorted(seats.items()):
    print(f'  {seat}: Blert target hit {hit / tot:.0%} of {tot // len(rooms)} critical attacks, from Blert tile {tile / tot:.0%}')
