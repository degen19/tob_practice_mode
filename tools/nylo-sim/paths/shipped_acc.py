import sys, glob, collections
exec(open('table_cv.py').read().split("print(len(recs)")[0].replace("files = sorted(glob.glob('/home/claude/blertdata/wide/*/*.json.gz'))", "files = sorted(glob.glob('/home/claude/blertdata/wide/*/*.json.gz'))[1::2]"))
T = {}
for l in open('/home/claude/tob_practice_mode/content/raids/tob-bloat/src/main/resources/tob/nylo_steps.tsv'):
    if l.startswith('#'): continue
    a = list(map(int, l.split('\t'))); T[((a[0], a[1]), a[2], (a[3], a[4]))] = (a[5], a[6])
def default(A, size, S):
    dx, dz = sign(S[0] - A[0]), sign(S[1] - A[1])
    return next((o for o in ((A[0] + dx, A[1] + dz), (A[0] + dx, A[1]), (A[0], A[1] + dz)) if o != A and free(*o, size)), A)
c = collections.Counter()
for r in recs:
    A, size, S, d = r[2], r[3], r[6], r[7]; B = (A[0] + d[0], A[1] + d[1])
    c['g11 centre'] += r[8] == B
    c['stop tile, plain steps'] += default(A, size, S) == B
    c['stop tile + step table'] += T.get((A, size, S), default(A, size, S)) == B
for k, v in c.items(): print(f'{k}: {v * 100 / len(recs):.1f}%')
print(len(recs))
