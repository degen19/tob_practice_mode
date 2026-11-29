import re, sys, collections
frozen_s1 = 0; late = collections.Counter(); her = collections.Counter(); n2 = collections.Counter(); t = []; lk = []; lined = 0; used = 0
for log in sys.argv[1:]:
    dec, pos = {}, {}
    for l in open(log, errors="ignore"):
        if m := re.match(r"maiden (\S+) t(\d+) her \d+ (.*)", l):
            fz = set(re.findall(r"(S1@\d+):\d+@\d+,\d+f", m[3]))
            pos[(m[1], int(m[2]), "frozen")] = fz
            for key, x, y in re.findall(r"(N2@\d+):\d+@(\d+),(\d+)", m[3]):
                pos[(m[1], int(m[2]), key)] = (int(x), int(y))
        if "lines up its Dinh's" in l: lined += 1
        if m := re.match(r"maiden (\S+) t(\d+) Melee@\S+ (dinhs|tdin\S*)", l):
            dec[m[1]] = int(m[2])
        if m := re.match(r"maiden (\S+) t(\d+) Melee fires Dinh at (\S+) from (\d+),(\d+)", l):
            k, tk, tgt, x, y = m[1], int(m[2]), m[3], int(m[4]), int(m[5])
            if tgt in pos.get((k, tk, "frozen"), ()): frozen_s1 += 1
            if k in dec: late[tk - dec.pop(k)] += 1
            if tgt == "her": her["south" if y >= 15 else "north" if y <= 8 else "east"] += 1
            if tgt.startswith("N2@"):
                p = pos.get((k, tk, tgt))
                if p: n2["south" if y >= p[1] + 2 else "other"] += 1
        if m := re.search(r"maiden trio \S+: Maiden dead at room tick (\d+).*leaked (\d+)", l):
            t.append(int(m[1])); lk.append(int(m[2]))
print(f"rooms {len(t)} mean tick {sum(t)/len(t):.1f} leaks/room {sum(lk)/len(lk):.2f}")
print("Dinh's ticks after its swing tick:", sorted(late.items()), " on her by side:", dict(her), " N2:", dict(n2), " lined up ahead:", lined, " on a frozen S1:", frozen_s1)
