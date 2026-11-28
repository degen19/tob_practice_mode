import glob, json, os, re, sys

X0, Y0 = 3160, 4435
DEATH_TICKS = 8
WEAPONS = {
    22325: "scythe", 28262: "barrage", 21015: "dinh's", 20997: "tbow", 11959: "chins",
    34681: "ascension xbow", 28922: "ralos", 26374: "zcb", 13652: "claws", 34715: "claws",
    21003: "elder maul", 12926: "blowpipe",
}
SPAWNS = {(13, 1): "N1", (17, 1): "N2", (21, 1): "N3", (25, 1): "N4a", (25, 3): "N4b",
          (13, 21): "S1", (17, 21): "S2", (21, 21): "S3", (25, 21): "S4a", (25, 19): "S4b"}
WAVE = {0: "70", 1: "50", 2: "30"}


def who(name):
    return re.sub(r"^freezer", "mfrz", name)


NPC_KIND = {8360: "maiden", 8361: "maiden", 8362: "maiden", 8363: "maiden", 8364: "maiden", 8365: "maiden",
            8366: "crab", 8367: "blood"}


def results(log):
    out = {}
    for l in open(log, errors="ignore"):
        m = re.search(r"maiden trio (\S+): (Maiden dead.*)", l)
        if m:
            out[m[1]] = m[2].strip()
    return out


def pack(path, scale, res):
    ev = [json.loads(l) for l in open(path)]
    key = re.search(r"-(mage\d+)\.jsonl$", path)[1]
    kill = max(e["tick"] for e in ev)
    ticks = kill + 1 + DEATH_TICKS
    players, npcs, hits, atks, leaks, swings = {}, {}, [], [], [], []
    for e in ev:
        t = e["tick"]
        if e["type"] == 4:
            p = players.setdefault(who(e["player"]["name"]), [None] * ticks)
            hp = e["player"]["hitpoints"]
            p[t] = [e["xCoord"] - X0, e["yCoord"] - Y0, hp >> 16]
        elif e["type"] == 8:
            n = e["npc"]
            o = npcs.setdefault(n["roomId"], {"k": NPC_KIND.get(n["id"], "npc"), "t": {}, "b": t})
            hp = n["hitpoints"]
            o["t"][t] = [e["xCoord"] - X0, e["yCoord"] - Y0, hp >> 16, hp & 0xFFFF]
        elif e["type"] == 10:
            atks.append([t, e["npcAttack"]["attack"], who(e["npcAttack"].get("target") or "")])
        elif e["type"] == 100:
            leaks.append([t, e["npc"]["roomId"], e["npc"]["hitpoints"] >> 16])
        elif e["type"] == 1000:
            h = e["hit"]
            hits.append([t, who(h["player"]), h["roomId"], WEAPONS.get(h["weapon"], f"id {h['weapon']}"), h["damage"]])
        elif e["type"] == 5:
            a = e["attack"]
            swings.append([t - 1, who(e["player"]["name"]), a["target"]["roomId"], a.get("move") or WEAPONS.get(a["weapon"]["id"], "attack"), a.get("distanceToTarget", -1)])
    births = sorted({o["b"] for o in npcs.values() if o["k"] == "crab"})
    waves = []
    for b in births:
        if not waves or b - waves[-1] > 5:
            waves.append(b)
    for o in npcs.values():
        if o["k"] == "crab":
            x, y = o["t"][o["b"]][:2]
            w = max(i for i, s in enumerate(waves) if s <= o["b"])
            o["n"] = f"{SPAWNS.get((x, 22 - y), '?')}@{WAVE.get(w, '?')}"
    claimed = set()
    for s in swings:
        land = [h for h in hits if h[1] == s[1] and s[0] <= h[0] <= s[0] + 8 and (h[1], h[0]) not in claimed]
        on = [h for h in land if h[2] == s[2]] or land
        if on:
            lt = on[0][0]
            claimed.add((s[1], lt))
            s += [lt, sum(h[4] for h in land if h[0] == lt)]
        else:
            s += [None, None]
    for p in players.values():
        for t in range(kill + 1, ticks):
            p[t] = p[t] or p[t - 1]
    for o in npcs.values():
        if o["k"] == "maiden" and kill in o["t"]:
            last = o["t"][kill]
            for t in range(kill, ticks):
                o["t"][t] = [last[0], last[1], 0, last[3]]
    return {
        "key": key, "scale": scale, "res": res.get(key, ""), "ticks": ticks, "kill": kill,
        "players": players,
        "npcs": [{"r": r, "k": o["k"], "t": o["t"], "n": o.get("n", "")} for r, o in npcs.items()],
        "hits": hits, "atks": atks, "leaks": leaks, "swings": swings,
    }


def main():
    base, out = sys.argv[1], sys.argv[2]
    rooms = []
    for scale, folder, log in (("Trio", "trio", "trio.log"), ("4s", "quad", "quad.log")):
        res = results(os.path.join(base, log))
        for f in sorted(glob.glob(os.path.join(base, folder, "*.jsonl"))):
            rooms.append(pack(f, scale, res))
    tick_of = lambda r: int(m[1]) if (m := re.search(r"tick (\d+)", r["res"])) else 9999
    rooms.sort(key=lambda r: (r["scale"] != "Trio", tick_of(r)))
    with open(out, "w") as fh:
        json.dump(rooms, fh, separators=(",", ":"))


main()
