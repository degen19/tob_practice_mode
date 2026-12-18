# Verzik sweep, 17 Dec

- `ext.py <recordings...>`: the Verzik room ticks of the friend's raid recordings (tob-recorder) into `rooms.pkl`.
- `crabori.py`: each crab's facing while it walks and on its detonate tick. `rweb.py`: her web spin, block and moves.
- `bmove.py 2 3 4 5`, `bunder.py`, `bweb.py`, `bwalk.py`, `brot.py`: Blert's top rooms (`tar xzf ../verzik-top.tgz -C
  data`, or `BLERT_VERZIK=<dir>`): her P3 chase, stepping out from under you, web timings, walk to webs, attack order.
- `rep.py`: an offline rule replay - our P3 movement and attack rules fed each recorded room's player tiles, her
  targets and her attack choices; prints every tick our rule disagrees with the game. `wcorner.py`: player moves
  across her corners during webs.
