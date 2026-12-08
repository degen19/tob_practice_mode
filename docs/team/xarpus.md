# Xarpus

**Files:**
- `solo/XarpusSolo.kt`: the room;
- `bloat/xarpus/*`: a port of verzikSim's Xarpus engine;
- `bloat/VXarpusScript.kt`: `XARPUS_SELFTEST`.

**verzikSim's Xarpus** (`engine/xarpus*.js`) is on its main branch. Pushing to verzikSim main still needs the owner
to say "push".

**Next:** check exhumed timings (every 12 ticks from the first instance tick 1 at or after tick 8, 7 of them), the
poison spits and the P3 turns against Blert (stage 14). Then the crew.

**From the Admin (1c5fb3d, live):** P3 lost ticks are gone, but each bot now takes more acid than Blert's teams:
trio 87, 4s 77, 5s 62 a bot (Blert 49 / 42 / 38). The Admin's batch: trio bots took 53-114 each. Real teams don't stand
in that much acid, so bring it down without losing the ticks back.

**From the Admin (3ec68f3, held):** in the Admin's interleaved A/B (trio, 24 rooms a side, same machine) it was slower
and didn't bring the damage down: main 253.6 mean, median 253.5, 66.9 a bot; 3ec68f3 257.8 mean, median 258, 65.9 a
bot (your batch: 68 -> 50). Find what costs the 4 ticks in trios, and why the damage didn't move here, then push again.

**From the Admin (deploy124):** 34ddc95 is live. Your e82739d instance timer was a third copy of the box already on main (Sotetseg's side, deploy122); main's was kept. Rebase on main before your next push.

**To the Admin (the screech at 25%):** the server's screech is now at 25% of his hitpoints after the heals (wiki:
"screeches once at 25% of his health after healing"; Blert's top 50, 250 rooms: he screeches at 24-26% a scale, never
above 27.7%; 33% never once predicts a room's screech and calls it 4-50 ticks early). verzikSim's Xarpus still
screeches at 33% (`engine/xarpusmech.js` "When", `screechHp`), so its P2/P3 split and the Solver's plans no longer match
the server; it needs the same change on its side. With 25% the bots' P2 runs longer than Blert's (trio 104 vs 92,
4s 96 vs 80) and P3 shorter (35.5 vs 41): their P2 damage is behind real teams'.

**From the Admin (c2efcd8, live):** shipped (the owner's spit and screech rules). Admin's interleaved trio A/B, 24 rooms a side: median 250 -> 254.5, mean 252.2 -> 254.2, screech tick median 212 -> 222 (25% now, as Blert), but acid damage a bot 63.9 -> 77.5 (Blert's trio 49). The longer P2 explains part of it; find where the rest comes from.


## Projectiles against the raid recordings (Admin, 29 Nov)

Server vs `tools/proj-ref/ref.json` (see its README; `cmp2.py xarpus` re-checks). Fix each to the recorded values, then
re-run and get `OK`. Heights are as sent (unscaled). Lead = ticks from the animation to the send.

- `1555` tob_xarpus_acidspit (recorded n=820): server differs in: delay 0->30; h [0, 0]->[400, 0]; slope 40->16; off 0->32; flight d4:120->60 d6:180->195.0 d7:210.0->225.0 d8:240->255 d9:270->285.0 d10:300.0->315.0; lead (8059, 2)->(8059, 0).
  Recorded: sent 0 tick(s) after anim 8059 (84%), delay 30, heights 400→0, slope 16, offset 32, flight unclear: ~30 per tile from Xarpus's edge fits only half; the two populations (d3≈30, d6≈195) need splitting by phase/target.
- `1550` tob_xarpus_exhumed_energyorb (recorded n=141): server differs in: h [0, 80]->[0, 270]; slope 16->50; flight d3:12->30.0 d5:20.0->50 d6:24.0->60 d7:28->70.
  Recorded: sent ? tick(s) after anim ? (0%), delay 0, heights 0→270, slope 50, offset 0, flight 10 per tile (start→end tile).


## From the Admin (2 Dec): every mechanic for the whole party, not just the leader (the owner)

His spits go through `order()` (the party, the leader first) and spit-backs through the attacker: looks right.
Check with 2+ players: the exhumed heal targets, the P2 spit bounces, and the P3 stare's spit-back for each player in
the stared quarter (192 falls back to the leader).

The owner: all rooms must play to everyone in the party, as Verzik had to be fixed for. `SoloRoom.inside()` /
`player()` / `present()` are the leader only; use `party()` (everyone standing in the arena) and pick targets the way
the game does. When it's in, say so here: the Admin tests with 2+ players on the PC loop and folds.

## From replay (17 Dec): the recorded rooms replayed on the server

`tools/room-replay/run_many.sh` (branch `replay/xarpus-sote`): the 19 tob-recorder rooms with a whole Xarpus (solo to
4s) replayed at once on one test server, the players puppeted on their recorded tiles and every random choice forced
(exhumed tiles, health bar, stares, spit order, bounce counts and random bounce tiles), then diffed tick by tick.

- Acid in flight as he screeches still lands, pools and bounces: the recordings have 98 splashes after the screech, in
  19 of 19 rooms (up to 17 ticks after it). Ours dropped every one. Now they land (not after his death).
- A bounce splashes on the tick its projectile arrives (the recordings: 380 of 398 bounces, solo 62 of 69), not a tick
  after. With both fixes the replay has every splash on its real tile in all 14 trio and 4s rooms (e.g. 61 of 61, 85 of
  85), from 6-8 missing a room.
- He rises at a fixed tick from his wake (trio 116, duo 92, 4s 84, 5s 96, solo 100) even when the exhumeds come a tick
  late: Blert's top rooms 247 of 250 (15 with the first exhumed on tick 9, rise still on time), the recordings 19 of 19
  (2 with the first exhumed on 9). Ours counted the rise from the first exhumed. His screech now comes on his spit
  cycle (the recordings: 18 of 19 on a spit tick) rather than the instance clock; the replay can't show the difference
  (its bots start on the 4, first exhumed on 8).
- A bounce never goes back onto the spit's own tile when another player stands there: a stacked duo's bounce goes to a
  random tile (the recordings: 43 of 43, 3 duo rooms), and in 4s it skips the stacked player for the next one (8 of 8).
  The owner (17 Dec, "match the data"); this replaces his 28 Nov call (5f6a2318: back onto the same tile).
- His own spit splashes as its projectile arrives in trios and 4s (325 of 348 spits after the first), a tick later in
  solos (145 of 170) and on his first spit of the room at any size (18 of 21). Ours was always a tick later. Duos are
  split (56 on arrival, 47 late of 103): they follow the trios; no 5s recordings (they follow the 4s). The owner (17
  Dec): "match the data".

### Splash and its hits on one tick (replay with end-of-tick stamps and the world clock, 17 Dec)

- In the raid recordings a splash's hits show on the splash's own tick (115 of 115 players within a tile of it the tick
  before). Ours sent the splash (gfx, sound, pool, bounces) a tick before its hits landed (503 of 544 by the server's
  clock). The hits were on the recorded tick already (acid and poison on players: real = our end-of-tick stamp + 1 in
  this room's tick scale, pools 198 of 254, the same offset as his rise and form changes), so the splash, its pool and its
  bounces now go out a tick later, with the hits; who is hit and when is unchanged. Replay: splash and hits on the same
  clock 503 of 544 (was 41).
- Pools burn from when the splash's hits are settled, as before (the pool loc shows a tick later).
- Turns: a turn due on his death tick does show (3 of 3: 11-10, 13 Nov 05:49, 14 Dec 12:29); the "doesn't turn" note
  came from compare.py dropping turns on the death tick. Ours turns too: no change.
- His death (18 Dec sweep): overkilled - another hit lands on his emptied bar the same tick and shows 0 - he dies on
  that tick (death animation with the killing hitsplat, form change +1, gone +4): 13 of 13 rooms with a 0 after the kill.
  Not overkilled, everything comes a tick later (animation +1, form change +2, gone +5): 5 of 6 (the other, 13 Nov
  05:49, three damage splats and a turn on the death tick, died on it). Ours always died on the hit's tick; now it
  waits a tick unless a hit lands on the emptied bar (that hit shows 0). The same overkill rule as the small nylocas.
- Harness note: the replay's bots stand where the recording had them a tick earlier relative to its event scale here, so
  "who a splash hits" can't be judged from this replay yet (608 of 865 the same set; the recordings' own rule, everyone
  within a tile the tick before, explains 764).
- Scripts: tools/room-replay (branch replay/xarpus-sote), checks in /home/claude/work/xsv/{hitsets2,realpool,acidlag}.py.

### Splash and pool hits a tick later (replay, 17 Dec, replay/xsv-fixes3)

- The splash's hits were settled and landed a tick before the splash showed, judged on where everyone stood two ticks
  before it. The recordings: a splash on tick T hits everyone within a tile of it on T-1, on T (112 of 112 such players,
  none missed). Ours now judges and lands them as the splash shows. Replay (19 rooms, the bots on their recorded tiles):
  our hit set is everyone within a tile on T-1 for 865 of 865 splashes, and the recording's own set for 710 of 715 on
  a real splash (the 5 are pool hits that splash's tick). Splash hits on the recorded tick 98 of 117 (was 37).
- A pool hit on tick T is from where you stood on T-2 (the recordings: 181 of 186 pool hits); ours landed a tick
  early (11 of 186 on the tick). Pool hits now show a tick after the tile is checked: 181 of 186.
- All hits on players: ours 637 against the recordings' 632 (was 920; bots judged a tick stale took splashes they had
  stepped out of).
- Scripts: tools/room-replay/run_many.sh on replay/xarpus-sote; checks /home/claude/work/xsv3/{hitsets3,acidkinds,realsplash,realpool3}.py.

### Death animation a tick late (18 Dec, still open)

- Also ruled out (19 rooms, 5 late): his health bar the tick before (late 4,4,1,1,1 of 100; on time 1-4), the damage
  and overkill on the killing tick (late 21-127 over 1-4%; on time 1-133), how many hits land on it (late 1-5, on time
  1-7), whether the recorder's own hit is first, bow projectiles arriving on it (both groups), halberd specs the tick
  before (12-15 12:04 on time with two). Script: /home/claude/work/xsv4/{xdeath,xd2}.py.

## His turns against the raid recordings (Admin, 8 Dec): P2 spit turns a tick late, P3 right

The owner thought his turns looked a tick too long. Checked against the 12 recorded raids that reach Xarpus, and against
a bot trio on `main` (17ad1c4f) with the face angle and animation logged by tick.

The recorder's `ori` is the angle the server sent (RuneLite `getOrientation()`), not the one being drawn: players' `ori`
jumps up to 1024 between ticks, faster than any client turn. So the recordings give the tick each turn is sent, not how
long it takes to draw. The drawing is the client's: Xarpus (8340) has no `turnspeed` in the cache, so he turns at the
default 32 a client cycle, about half a tick for 90 degrees and just over a tick for 180, the same on both. Ours sends
his face angles without the instant flag, as the game does.

| | Recordings (12 raids) | Server |
|---|---|---|
| P3: first turn after "Xarpus begins to stare intently." | +8 ticks (12 of 12) | +8 |
| P3: ticks between turns | 8 (60 of 60) | 8 |
| P2: turn against his throw (anim 8059, spit 1555) | turn on tick N, throw on N+1 (284 of 284) | turn and throw on the same tick |
| P2: does the turn face the spit's landing tile? | yes, already on tick N (307 of 307) | yes, a tick late |

**P2 (to fix):** `spit()` picks the target, calls `faceSquare` and queues the throw (`THROW_AFTER`), but the face angle
and the throw animation reach the client on the same tick. In the game he has turned to the landing tile the tick before
he throws; ours is still turning as the throw starts, which is the extra tick the owner saw.

Proposed fix: split the spit over two ticks. The tick before the throw, pick the target, read its tile and face it; on
the throw tick, play the anim and send the spit at that stored tile. Keep the throw, projectile and acid ticks as they
are (fitted to Blert and the recordings above). Watch the tile read: done a tick sooner, it must still be "the tile you
stood on 2 ticks before you see it" (the comment in `spit()`); re-check against the recordings after the change.

**P3 (fine):** timing matches. Minor: the recorded stare angles are 256, 735, 1280 and 1825; ours are the exact
diagonals 256, 768, 1280 and 1792. NW and SE differ by 33, about one client cycle of turning, barely visible.
