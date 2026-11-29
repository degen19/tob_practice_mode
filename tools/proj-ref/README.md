# Projectiles against the raid recordings

`ref.json` is every ToB projectile in the friend's tob-recorder raids (data/tob-recorder branch), aggregated per
room, spotanim and source: n, delay (client cycles from the send to the start), heights as sent (the packet carries
them unscaled), slope, start offset, flight cycles by tile distance, and `anim_lead`: which animation the source (or,
for tile-fired attacks, the room's boss) last played and how many ticks before the send. No names or chat.

- `ref.py <recorder dir> ref.json`: rebuild it.
- `projlog.patch`: apply to a scratch checkout only (never commit) to log `PROJLOG`/`ANIMLOG` lines with the tick.
- `SCRATCH=<checkout> ./runall.sh [maiden nylo bloat xarpus sote verzik]`: one bot room each, logs in `server/`.
- `python3 cmp2.py [room]`: OK/BAD per projectile, naming each field that differs (old->recorded).
- `REC=<recorder dir> python3 dfit.py <ids>` (npc/player-fired) and `tfit.py <ids>` (tile-fired): which distance
  makes flight = a + b*D. Thralls: 10 + 5 per tile from the thrall's tile to the target's south-west tile (98%).

Land on the same tick as the game: sent on the recorded lead tick, then delay + flight. A projectile's hit lands on
the tick it arrives (rounded up), so fixing the flight moves the hit; say so when you change one.
