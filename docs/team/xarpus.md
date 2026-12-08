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
