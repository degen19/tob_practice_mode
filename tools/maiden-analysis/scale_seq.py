import json, glob, collections, sys
defs = json.load(open("/home/claude/tob_practice_mode/tools/blert/defs/attack_definitions.json"))
NAME = {d["protoId"]: d["name"] for d in defs}
SP = {(13, 1): "N1", (17, 1): "N2", (21, 1): "N3", (25, 1): "N4", (25, 3): "N4", (13, 21): "S1", (17, 21): "S2", (21, 21): "S3", (25, 21): "S4", (25, 19): "S4"}
SH = {"TWISTED_BOW": "tb", "SCYTHE": "scy", "ZCB_SPEC": "zcbS", "TONALZTICS_SPEC": "ralos", "CLAW_SPEC": "claw", "CHALLY_SPEC": "hal", "ELDER_MAUL_SPEC": "maul", "BLOWPIPE": "bp", "CHIN_BLACK": "chin"}
scale, wave, lo, hi = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4])
rows = collections.Counter()
for f in sorted(glob.glob(f"/home/claude/blertdl/maiden/{scale}/*-*.json")):
    ev = json.load(open(f)); births = {}
    for e in ev:
        if e["type"] in (7, 8) and e["npc"]["id"] == 8366 and e["npc"]["roomId"] not in births:
            births[e["npc"]["roomId"]] = (e["tick"], SP.get((e["xCoord"] - 3160, 4457 - e["yCoord"]), "?"))
    ts = sorted({t for t, _ in births.values()}); st = [ts[0]] if ts else []
    for t in ts[1:]:
        if t - st[-1] > 5: st.append(t)
    if len(st) <= wave: continue
    s = st[wave]; spawned = sorted(n for t, n in births.values() if t == s or (s <= t <= s + 2))
    atk = [e for e in ev if e["type"] == 5]
    roles = collections.Counter(); out = []
    pl = sorted({e["player"]["name"] for e in atk})
    fz = {n: sum(1 for e in atk if e["player"]["name"] == n and "BARRAGE" in NAME.get(e["attack"]["type"], "")) for n in pl}
    pl.sort(key=lambda n: -fz[n])
    for n in pl:
        seq = []
        for e in atk:
            if e["player"]["name"] != n or not (s + lo <= e["tick"] <= s + hi): continue
            a = NAME.get(e["attack"]["type"], "?"); a = "B" if "BARRAGE" in a else "R" if "RUSH" in a else SH.get(a, a.lower()[:6])
            tg = births.get((e["attack"].get("target") or {}).get("roomId"), (0, ""))[1]
            seq.append(f"{e['tick'] - s:+d}{a}{('.' + tg) if tg else ''}")
        out.append(" ".join(seq))
    print(f[-41:-33], "spawned", ",".join(x for x in spawned if x[1] in "12"), "|", " || ".join(out))
