"""bigs_ours.py LOGGLOB: per wave spawn, the share the bots left to run out (nylofate: anything but killed, or age >= 50)."""
import sys, re, glob, collections
seen = collections.Counter(); left = collections.Counter()
for f in glob.glob(sys.argv[1]):
    for m in re.finditer(r'^nylofate \S+ t\d+ w\d+ (big|small) (\w+) age (\d+) @\S+ key (\S+)', open(f, errors='ignore').read(), re.M):
        kind, how, age, k = m.group(1), m.group(2), int(m.group(3)), m.group(4)
        p = k.split(':')
        if len(p) != 4: continue
        key = (int(p[0][1:]), p[1] + ',' + p[2], p[3])
        seen[key] += 1
        if how != 'killed' or age >= 50: left[key] += 1
for key in sorted(seen):
    if key[2] == 'B' or left[key] / seen[key] >= 0.2:
        print(f'  w{key[0]:2d} {key[1]:6s} {"big" if key[2] == "B" else "small"}: left {left[key] * 100 // seen[key]}%')
