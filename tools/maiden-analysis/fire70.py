import re, sys, collections
c = collections.Counter()
for log in sys.argv[1:]:
    L = open(log, errors="ignore").read().splitlines()
    procs = {}
    for l in L:
        if m := re.search(r"maiden trio (\S+): .*procs at ([\d/]+)", l):
            procs[m[1]] = [int(x) for x in m[2].split("/") if x]
    seen = set()
    for l in L:
        m = re.match(r"maiden (\S+) t(\d+) Mage (?:fires|threw) (?:Barrage|Rush|Ice Rush) at \S+@(\d+)", l)
        if m and m[1] in procs and m[3] == "70" and m[1] not in seen:
            seen.add(m[1])
            c[int(m[2]) - procs[m[1]][0] - 1] += 1
print(sorted(c.items()))
