"""steps_table.py OUT.tsv: the step Blert's nylocas most often take from each floor tile toward the tile they stop on,
keyed by (tile, size, stop tile), where it differs from the server's default (diagonal, then x, then z toward the stop).
Entries that would send a nylo round in a loop instead of reaching its stop are dropped."""
import sys, glob, collections
OUT = sys.argv[1]
exec(open('steps3.py').read().split("files = glob.glob")[0])
files = sorted(glob.glob('/home/claude/blertdata/wide/*/*.json.gz')) + glob.glob('/home/claude/blertdata/replay/*/*/*.json') + glob.glob('/home/claude/blertdata/nylo/*/*.json')
tab = collections.defaultdict(collections.Counter); rooms = 0
for f in files:
    try: s = extract(f)
    except Exception: continue
    rooms += 1
    for k, p in s['npos'].items():
        parts = k.split(':')
        ts = sorted(p); size = p[ts[0]][2]
        if len(parts) == 4 and parts[0] != 'wNone': off = next((t for t in ts if not in_lane(*p[t][:2])), None)
        elif len(parts) == 5: off = ts[0]
        else: continue
        if off is None: continue
        still = next((a for a, b in zip(ts, ts[1:]) if a >= off and p[a][:2] == p[b][:2]), None)
        if still is None: continue
        sx, sz = p[still][:2]
        if not any(beside(sx, sz, size, q) for q in PILLARS): continue
        for a, b in zip(ts, ts[1:]):
            if b != a + 1 or a < off or b > still: continue
            A, B = p[a][:2], p[b][:2]
            if A != B: tab[(A, size, (sx, sz))][(B[0] - A[0], B[1] - A[1])] += 1
def default(A, size, S):
    dx, dz = sign(S[0] - A[0]), sign(S[1] - A[1])
    return next((o for o in ((A[0] + dx, A[1] + dz), (A[0] + dx, A[1]), (A[0], A[1] + dz)) if o != A and free(*o, size)), A)
best = {}
for key, c in tab.items():
    if sum(c.values()) < 3: continue
    d, n = c.most_common(1)[0]
    A, size, S = key
    B = (A[0] + d[0], A[1] + d[1])
    D = default(A, size, S)
    if B != D and free(*B, size) and n > c[(D[0] - A[0], D[1] - A[1])]: best[key] = B
def reaches(A, size, S):
    seen = set()
    for _ in range(40):
        if A == S: return True
        if A in seen: return False
        seen.add(A)
        nxt = best.get((A, size, S)) or default(A, size, S)
        if nxt == A: return False
        A = nxt
    return False
changed = True
while changed:
    changed = False
    for key in list(best):
        if not reaches(*key):
            del best[key]; changed = True
with open(OUT, 'w') as out:
    out.write('# x\tz\tsize\tstop x\tstop z\tnext x\tnext z - the step Blert nylocas take toward their stop tile, where it differs from diagonal-then-x-then-z\n')
    for (A, size, S), B in sorted(best.items()):
        out.write(f'{A[0]}\t{A[1]}\t{size}\t{S[0]}\t{S[1]}\t{B[0]}\t{B[1]}\n')
print(rooms, 'rooms', len(tab), 'keys', len(best), 'entries')
