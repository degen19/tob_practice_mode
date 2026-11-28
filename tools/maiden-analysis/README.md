# Maiden analysis scripts (room/maiden)

Working scripts for the Maiden bot crew. They assume this repo at `/home/claude/tob_practice_mode`, the Blert rooms
unpacked at `/home/claude/blertdl/maiden/<scale>/` (`tar xzf tools/blert/maiden-top.tgz -C /home/claude/blertdl`, trio:
`tools/blert/blert-top.tgz`, its `maiden3/` as scale 3) and write logs to `/tmp`.

Batches (build first: `./gradlew -q --max-workers=1 :server:app:classes`; after a rebase onto main, `:or-cache:buildCache`):
- `ab_trio.sh PREFIX N`: N traced trio batches of 12 rooms -> `/tmp/PREFIX<i>.log`.
- `quad_traced.sh /tmp/x.log`: one traced 4s batch of 12 (recordings copied to `/tmp/x_rec`). Env passes through
  (e.g. a test switch). Run batches one at a time: `batch.sh` waits for any running server to exit first, so an
  orphaned `gradlew :server:app:run` / `GameServerKt` stalls the next batch - kill it.
- 48 rooms a side before calling a difference (24 rooms is ±3 ticks of noise; trio swings 126-129 between runs).

Reading traced logs:
- `dinh_check.py logs...`: rooms, mean kill tick, leaks; Dinh's ticks after its swing tick (0 = on time), sides, N2.
- `dinh_lost.py logs...`: the melee's lost ticks between the 70s and 30s procs (to the Dinh's, after it, other).
- `melee_gaps.py logs...`: every melee gap past its weapon's speed, grouped, with an example room/tick.
- `fz_idle.py` / `fz_holds.py logs...`: 4s freezers' idle ticks / waits and stands by role and phase.
- `fire70.py logs...`: the trio mage's first freeze tick a wave.
- `pack_recs.py`: packs `.data/recordings/maiden*.jsonl` into `rooms.json` for the replay page.

Blert (`/home/claude/blertdl`):
- `scale_seq.py <scale> <wave 0|1|2> <from> <to>`: each player's attacks around a spawn, freezer first.
- `duo_tick.py`, `duo_obl.py`: duo freezer rhythm vs partner; Obligator thrust/smash hits.
- `five_stack.py`, `five30.py`: 5s blitz/thaw/stack timing; where the 30s 3s/4s are frozen.
