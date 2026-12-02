# Bloat sim

An offline Pestilent Bloat room, checked against Blert's fastest rooms: the server's `BloatRoom.kt` and this sim run the
same rules.

## Data

`tools/blert/bloat-top.tgz` holds the 30 fastest Normal-mode Bloat rooms per scale (Blert, sorted by the Bloat split),
one events file each. Unpack it here: `tar xzf ../blert/bloat-top.tgz` (makes `top/`), or point `BLOAT_TOP` at a copy.

- `stuns.py`: which rooms had a hand stun (a player on a splat tile the tick before it lands). It writes
  `top/clean.json`: 140 of the 150 rooms are clean (solo 30, duo 28, trio 28, 4s 26, 5s 28).
- `profile.py`, `down.py`: downs, weapons, stalls and swing ticks per scale.
- `dmgfit.py`, `fit_traces.py`, `replay_check.py`: the hit models, fitted by replaying Blert's own attacks against its
  hitpoints tick by tick.

## The room (`bloat.py`)

A port of `BloatRoom.kt`'s tick: his loop, speed by hitpoints, turns, the down windows (39-46 first, then 38-45 or
34-41), the stomp's Defence reset, hands (16 a drop, landing 3 ticks later, checked against where players stood the
tick before) and the half/full damage rule.
