# Sotetseg

**Files:**
- `solo/SoteSolo.kt`: the room in the raid;
- `bloat/sote/*`: `SoteEngine` is a line-for-line port of verzikSim's `engine/sote.js` runSote, every scale (prefires,
  horn, mauls, ZCBs, orbs, the death ball, maze stalls on a phoenix necklace, shark and redemption skips, Lightbearer,
  thralls, P3 halberd); `SotePlan.of(team)` is the sim's default team (cli/sote.mjs --full); running the maze isn't
  ported;
- `bloat/sote/SoteMaze.kt`: the sim's maze (sotemaze.js) for running it;
- `bloat/VSoteScript.kt`: `::simsote [1-5] [pneck | shark | noneck | redemption | run] [median | top10 | top50 | ...]` and
  `SOTE_SELFTEST=5/s1,2/run/s3,...` (team/way/seed);
  `SOTE_TRACE=1` logs every tick (her HP, each bot's tile, HP and attack) for replays.

**Parity:** the same seed gives the same raid as verzikSim, log line for line:
`tools/sote-parity/check.sh <verzikSim dir> <team> <raids>` (after `./gradlew -q :content:raids:tob-bloat:classes`).
Change a mechanic on both sides (verzikSim is in `degen19/verzikSim.JS`; use a branch there).

**Blert (top 50 by scale, regular, 2026-11-27):** medians solo 468, duo 220, trio 159, 4s 144, 5s 135 ticks; every top
team skips both mazes. The sim's damage per scythe swing matches ordinary Blert raids (solo 36.9 vs 37.2, duo 40.6 vs
41.0, trio 41.7 vs 40.8); the top 50 are each team's luckiest runs and sit in the sim's fastest ~10%, so `top50` picks
raids from that end rather than making the bots hit harder.

**Live room (Blert):** every scale flinches - prefire t5, P1 maul t10, scythes on her attack ticks, each bot a tile back
out of her reach between swings and in on the swing tick; the west bot drops a shark at the top of column 1 on t12-13;
at a maze the crossers are teleported to column 1 south of the maze on proc +3, run up it two tiles a tick from the
tick before the stall, cast NPC Contact on row 3 (a shark skipper runs up column 11 if others stall), and off the top
swing first from the tile beside her nearest them. Running: they follow the maze's best route.

**Crossings on Blert (top 50):** duos 61 on a necklace, 20 shark skips, 1 run; trios 142 / 16 / 15; ordinary trios
mostly run (164 of 174). The sim's shark skip kills a duo bot in 7% of raids (one skip) and 64% (two, `noneck`).

**Open question for the owner:** on Blert 10-18% of her attacks are melees even on flinching teams (adjacent players:
~20% when they swung on her tick, ~50% otherwise); the sim only melees a player who swung the tick before (~1%), so
its bots cast more vengs than Blert's (duo 8.5 vs 4.6 a raid, 5s 10.9 vs 6.7).

**Next:** the bots' look per scale (kits still show void for ranged; the sim's numbers are Masori), running the maze,
and where the plan itself can beat the default (the sim's solver finds solos ~2% faster).

## From the Admin (29 Nov, the owner's maze skip): a click on her as the stall ends is lost

The owner skips the maze with a stall (NPC Contact, or Humidify + SBS) while red-clicking the shark dropped in the
room (Take: a ground item, so the path carries on through the stall since dbb6dde). He comes out of the stall the
tick he finishes the maze and clicks Sotetseg that tick, but keeps walking to the shark (`docs/team/refs/
server_sote_skip_click_lost.mp4`, `server_sote_contact_skip.mp4`; the real game: `real_sote_maze_contact.mp4`).
Real teams click her the tick they reach the yellow tile and swing the next.

What the Admin found (not yet reproduced in the room):
- `OpNpcHandler` drops a click outright while the player is delayed (`clearMapFlag(); return`), and returns WITHOUT
  clearing the old action when the NPC lacks the op (`hasOp` false). Either way the shark's Take keeps going.
- SoteSolo makes her attackable (transmog to `npc.tob_sotetseg_combat`) only on instance tick 1 after you're off
  the maze ("off on a 4, she's attackable on the 1 after"). A click in between hits the non-combat form.
- Outside the room it's fine: in the Admin's harness, an Attack clicked on the stall's first free tick swings the
  next tick, with or without NPC Contact.

Found (Sote room, 29 Nov): the first lead. In `server_sote_skip_click_lost.mp4` the Spellbook Swap goes off on server
tick C (instance tick 2), she turns attackable on C+3 (instance tick 1, as she should) and the owner clicks her that tick;
the server reads that click at the start of C+4, the cycle his stall's delay ends, while `isDelayed` still counted him
delayed, so `OpNpcHandler` dropped it and the shark's Take went on. Blert agrees with the room otherwise: she turns
attackable 1 tick after the crossers are off the top (team scales: 35 of 37 mazes) and the first swing is the tick after
that (82 of 93); after an NPC Contact at C she is attackable on C+7 and the caster swings on C+8 (171 of 201), so a click on
the stall's last locked tick is taken in the game. Fixed in the engine: on the cycle a player's delay ends, their input is
read after the delayed script resumes (`PlayerInputProcess` / `PlayerMainProcess`), not dropped
(`api/net` integration test `PlayerHeldInputTest`).
Checked against the raid recordings (`data/tob-recorder`, 21 with Sotetseg, 29 Nov): after his NPC Contact (anim
4413 on C) she turns attackable on C+7 and he clicks Attack that tick; the swing is C+8 (2 of 4; in the other 2 he ate
on C+8 and swung on C+9 - the owner: that is him losing a tick, not the game, so play swings on C+8). The death ball changes his HP 16 ticks after her cast anim (7 of the 9 clean balls), as on Blert and the
server since 06dcd20.

**From the Admin (deploy122):** your instance timer box and the Nylo agent's were the same feature (same ids and files); main has Sotetseg's side (it also shows to watchers and sits in pvp_icons). Rebase on main before your next push.

## Projectiles against the raid recordings (Admin, 29 Nov)

Server vs `tools/proj-ref/ref.json` (see its README; `cmp2.py sote` re-checks). Fix each to the recorded values, then
re-run and get `OK`. Heights are as sent (unscaled). Lead = ticks from the animation to the send.

- `1606` tob_sotetseg_maging (recorded n=538): server differs in: flight d1:186.0->111 d4:183.0->180 d6:186.0->201.0.
  Recorded: sent 0 tick(s) after anim 8139 (89%), delay 23, heights 106→124, slope 16, offset 64, flight 180 fixed for 70% (the rest are the d6/d7 201/231 sends): check.
- `1607` tob_sotetseg_ranging (recorded n=139): server differs in: delay 0->15; flight d1:186->201.0 d7:186.0->201.0; lead (8139, 2)->(8139, 0).
  Recorded: sent 0 tick(s) after anim 8139 (59%), delay 15, heights 124→96, slope 8, offset 0, flight unclear: 201 for most; ties to the orb landing (see SPLIT_PROJ).

## Maze: no floor light-up on a wrong tile (the owner, 29 Nov 22:58, clip to the Admin)
Stepping on a wrong maze tile should light the floor (the game's loc/graphic on that tile); ours shows nothing. The raid
recordings (data/tob-recorder, "Sotetseg maze" scenes) log every obj and graphic on the tile you step on - match them.


## From the Admin (2 Dec): every mechanic for the whole party, not just the leader (the owner)

Still leader-only in `SoteSolo.kt`: her attacks (`step()` 181: `inside()` is the only target), the follow-up
landings (204, 229, 266), the death ball (`deathBall`), the hold before the maze teleport (297) and the whole maze
(`mazeTick` 340: `present()`): one player is sent below, everyone else runs it above, and tornadoes chase the
runners. Her autos go to a random player in range; the death ball to the one she picks; the maze picks one player for
the realm below.

The owner: all rooms must play to everyone in the party, as Verzik had to be fixed for. `SoloRoom.inside()` /
`player()` / `present()` are the leader only; use `party()` (everyone standing in the arena) and pick targets the way
the game does. When it's in, say so here: the Admin tests with 2+ players on the PC loop and folds.
