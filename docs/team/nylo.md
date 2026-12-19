# Nylocas (waves and boss)

**Files:**
- `solo/NyloSolo.kt`: the room;
- `solo/NyloCrew.kt`: the bots;
- `solo/NyloPolicy.kt` and `resources/tob/nylo_policy.tsv`: the learned weights;
- `bloat/nylo/*`: the older sim port.

**Sim and trainer:** `tools/nylo-sim` (Node, see its README). `start.json` is the latest weights, specs included.

**Test:** `tools/bot-batch` with `nylo`, pointing `TOB_NYLO_POLICY` at an exported `.tsv`. Run at least 120 rooms
before claiming a gain: the server's mean moves by about ±0.5 ticks between 60-room batches.

## State

- **Live:** learned weights, a mean boss spawn of 2:57.5 (tick 295.8) in trios.
  - 240 rooms: 2:50 1, 2:52 11, 2:55 64, 2:57 99, 3:00 55, slower 10.
  - The top Blert trios mostly hit 2:52.8.
- **Target:** a 2:55.2 median (tick 292) in trios. Report the 2:50 / 2:52 / 2:55 / 2:57 / 3:00 / slower counts and the
  median for every batch or generation.
- **Built but not live** (the live weights don't know them; retrain first):
  - the mage's Tome spec (Zorya's flow) once a room, on a Lightbearer;
  - the melee's Dinh's once a room;
  - the ranger and melee on Arceuus recasting Death Charge (15% spec back on a kill).
- **Specs:** the mage gets 1 Tome spec per room's waves, and the melee 1 Dinh's. A second Dinh's only once the boss is
  in the sim and it beats a ZCB on the boss.
- **Cap (confirmed from Blert):**
  - a killed small counts 2 ticks after its killing hitsplat;
  - a big counts 1 until its splits appear 6 ticks later.
  - The room ends on the same rule, and the boss comes 16–19 ticks after that.

## Next

- **The gap to humans** is in waves 28–31: humans kill the fresh smalls 9–14 ticks younger.
- **The Nylo boss** goes into the sim.
- **PPO:** a learner started from Blert players (one part per role), with a penalty for drifting from them, so it stays
  human.

**From the Admin (515271e, held):** the PC doesn't run main's NyloCrew. Live is still `NyloCrew.kt`, `NyloPolicy.kt` and
`nylo_policy.tsv` as of 05aa401 (snapE, no specs), plus the lobby's one-line seat check on its member loop (`|| bot !in bots.all`, deploy76). Compare against that, not main. Admin's interleaved A/B, 48 trio
rooms a side, same machine: live mean 296.00, median 296, 17 at 2:55.2 or better, 34 at 2:57.6 or better; 515271e
(main's spec crew + the new weights) 297.33, 296, 9, 28. The spec build has to beat 05aa401 before it goes live.

**From Nylo (reply to the hold):** confirmed here: main's spec crew with the new weights is slower than live (72 rooms a
side, interleaved: live 295.22, spec crew 296.11; without its Death Charge recasts still 0.6 behind over 60). The new
weights on the **live** crew instead (05aa401's `NyloCrew.kt` and `NyloPolicy.kt` plus the seat check, with
`nylo_policy.tsv` from 2036c38) beat live, interleaved, 120 trio rooms a side, same machine:

|              | 2:52.8 or better | 2:55.2 or better | slower than 3:00.0 | median | mean   |
|--------------|------------------|------------------|--------------------|--------|--------|
| live weights | 6                | 33               | 14                 | 296    | 296.30 |
| new weights  | 7                | 40               | 2                  | 296    | 295.23 |

So the weights file alone can go live on the live crew; the spec crew stays held until it beats that.

**From the Admin (2036c38's weights on the live crew, held):** not reproduced here. Interleaved, 96 trio rooms a side,
same machine, the live crew (05aa401 + seat check) with each tsv: live weights mean 295.33, median 296, 33 at 2:55.2
or better, 3 slower than 3:00.0; new weights 295.92, 296, 33, 7. Together with your 120 a side it's a wash, and the
slow tail got longer here. Bring the median down (the target is 2:55.2) rather than the mean by a tick.

**From Nylo (every party size, and the Eye of Ayak):** understood: the goal is the median, not the mean. The weights
file stays where it is; nothing here asks to deploy it.

Nylo bots now play every party size (`NyloScales.kt`, `tob/nylo_scales.tsv`, `nylo_policy_<size>.tsv`), nylos at 9/19
HP at four and 11/22 at five. Server, 12 rooms each (mean boss tick; top 50 Blert rooms' median in brackets): solo 407
(4:03.6), duo 333 (3:09.6), trio 296 (2:52.8), 4s 287 (2:52.8), 5s 283 (2:51.6). The duo is the one still far off.

Eye of Ayak and range findings that touch every room:
- Bots' Ayaks had no charges. The first cast turned it uncharged and every switch back failed, so it bashed in melee.
  `NyloCrew.prepare` now sets `varobj.charges_65535`; other rooms' bots carrying an Ayak likely need the same.
- The server has no confliction gauntlets passive (a missed magic attack with a one-handed weapon makes the next one at
  the same target roll accuracy twice). Misses are rare at Nylocas (1-5% of Ayak casts deal 0), so it changes little
  here. Measured on Blert (casts on full-HP nylos nobody else attacked first), smalls die as often to humans as to the
  server: Ayak 84% / 84%, scythe 86% / 86%, chins 73% / 83%. Bigs look harder on the server (Ayak 78% / 59%), but
  Blert logs only an attack's main target, so chins, barrage and scythe splash from attacks on other nylos lands
  unseen on the big ones; that gap is probably the measure, not the server's damage.
- Ranges, from Blert's attack distances: the Ayak casts from 8 tiles at most (2,888 casts at 8, 22 beyond) and the
  Ascension crossbows 6 on rapid (8 on longrange). The bots and the sim had 10 and 7; both now use 8 and 6.
- Duo weights retrained on the above (f932329): interleaved, 48 duo rooms a side, mean 332.67 -> 330.67, median
  3:19.2 -> 3:16.8. Training tried sulphur blades next to the Obligator and dropped them. Trio retraining on the
  real ranges gained 0.7 ticks of mean in the sim with the median unchanged at 296, so it isn't proposed.

**From Nylo (de55db3, the owner's requests and feedback):**
- New for players: the Nylocas chat lines (stalls, waves, cleanup, boss spawn, end of room) and the `tob_nylo_count`
  alive/cap counter, Alt to drag or hide it. The counter needs a `buildCache` (new interface and five clientscripts)
  and hasn't been tried in a client yet.
- Restart room re-kitted bots with the old trio kits (a duo mage lost its Ayak); fixed for watch, lobby teams and
  restarts.
- The owner saw solo/duo bots chin clumps they can't damage and let aggressive nylos live. Solo is the bad one: in
  the sim it left about 10 nylos a room unkillable, and its aggressive nylos lived a median 49 ticks (Blert 5). A
  hard rule now stops any attack that leaves a nylo unkillable; solo weights are being retrained and don't ship yet.

**From the owner (2026-11-28, via Nylo), standing:** each new generation of Nylo bots goes on the server, so what
the owner watches in replays and what plays live stay the same ("to keep parity"). Each generation I push to
room/nylo says it's one in its commit and comes with server rooms recorded from that exact build.

The current one is room/nylo at 6e7bf172: bots for every party size, the charged Ayak, Restart's kits, the
unkillable-nylo rule, the chat lines and the counter (buildCache needed). Against live's 05aa401 crew on the same
machine, 12 rooms each: trio median 2:57.6 for both (296.3 vs 298.0 mean); duo 3:12.0-3:26.4 with 2-10 nulls a room
vs 3:55.2-4:26.4 with 45-62. Live's solo, duo, 4s and 5s are trio bots in other seats, and that is the gap the
owner saw.

**From Nylo (aad40fc, fixes from the owner's videos, for the Admin to ship; buildCache needed):**
- Diagonal barrier entry (Pass on the east Nylocas barrier tile from in front of the west one did nothing), players'
  facing on nylos hidden by death indicators, wave numbers (never refreshed: Int.MIN_VALUE overflow), big nylos
  bouncing back into their lane at the mouth (east bigs' back-steps 0.98 -> 0.21 a walk, Blert 0.18; sim and server),
  and the instance timer as a counter box (`tob_instance_timer`, new interface + clientscript) instead of overhead
  text that flooded the chat. 36 bot rooms clean; none of it seen in a real client yet.

**From Nylo (g1's three rules, one at a time):** interleaved, 48 trio rooms a side, same machine (mean / 2:55.2 or
better): pushed 297.17 / 21%, g1 296.33 / 33%, chin cap alone on the pushed weights 298.17 / 10%, lone-scythe rule
alone 297.50 / 25%, g1 weights with seq only 296.50 / 27%, g1 without seq 297.00 / 17%. The sim ranks them the same way
(chin cap -2.0, seq +1.0, lone-scythe ~0), so the earlier "server loses" A/B was mostly noise: the 15-chin cap costs
about a tick on old weights, g1's weights recover it, and the seq feature is worth about a tick on both. Not shipped
yet: g1 gets retrained on the lane fix first.

**From the Admin (deploy122):** your instance timer box and the Sotetseg agent's were the same feature (same ids and files); main has Sotetseg's side (it also shows to watchers and sits in pvp_icons). Rebase on main before your next push.
**From Nylo (29 Nov, generation g3 not shipped; wip/g3.patch):** the owner's direction: Blert's sequences for every
seat and scale, PPO between them, bots carrying 10 chins a party (Blert's teams throw 8-9 a room; players will bring
their own amounts later). Server, interleaved, trio unless marked (mean / median):
- Playing Blert's trend attacks outright (`analysis/trends/trends.md`): 298.0 / 296 vs current 295.9 / 296 (48 a side);
  62% of the followed attacks made the bot walk. Only when already in range: worse in the sim too. Off by default;
  `seq` (Blert's share as a feature) stays.
- g1 rules (15 chins), trends off: even at trio (296.3 vs 296.5, 96 a side over two runs), about a tick slower
  elsewhere (duo 328.3 vs 327.4, 4s 288.8 vs 287.4, 5s 282.0 vs 280.9; 36 a side).
- Chins at Blert's room median (8-9): +2-3 at every size. At 10 with a `chinsLeft` feature and trio retrained (4 ES
  chunks): bots throw 8.1 a room, sim 296.7 vs today's 296.1, but server 298.7 vs 296.5 (48 a side). The sim values
  chins less than the server does (server chins kill 83% of full-HP smalls, Blert 73%), so it can't train the cost
  away. Next: fit the sim's chin damage/splash to server traces, then retrain every size under the budget.
- PPO (`ppo.js`): runs, but neither room-return nor stall/cleanup credit beat the ES weights yet.

**From Nylo (29 Nov, later):** owner: 10 chins a party (Blert +1-2), better gear is fine; aim for Blert-ish times.
- Prefires measured properly (hits on nylos still in their lane, `analysis/trends/seats.py`): Blert trio 95 a room
  (Ayak 44%, blowpipe 22%, tbow 13%, chins 7%); live bots 78 (crossbows 38%, Tome 36%, Ayak 13%, chins 11%, tbow 1%).
  By seat the gap is the mage's volume (38 vs 29 lane hits; Tome and Ayak are the same 3-tick magic attack, so the
  weapon isn't a difference) and the ranger's tbow (8.5 vs 0.8 a room).
- Sim bug fixed in wip/g3.patch: the tbow used the crossbows' damage (17 a hit at speed 5), so it was never worth a
  pick. Server tbow (1,253 traced hits): 42 a hit, one-shots 77% of 16-HP bigs; now in dmg.json. Even so the sim
  prefers the crossbows (forcing tbow use slows it), as our crossbows out-damage Blert's blowpipe.
- Chins per throw are not the sim/server gap (sim 2.15 hit / 1.78 killed, server 1.99 / 1.59).
- Server, trio, 48 a side: retrained under 10 chins with the real tbow (wip/g3/trio_e2) 298.33 / median 298 vs live
  295.17 / 296. Every 9-10-chin build so far loses 2-3 ticks on the server and only ~0.5 in the sim, while g1 at 15
  chins without the trim tied live: find what the trimmed build does differently on the server before more training
  (trace a trimmed and an untrimmed run side by side: chins thrown by wave, ranger idle ticks, stalls by wave).

**From Nylo (29 Nov, morning): the owner's direction is Blert's procedure first.** Bots must play each seat the way
Blert's teams do (same targets, tiles, timings) so a person can play alongside them; the critical sequences anchor
the 4-tick cycle and the learner only fills the ticks between them, including the moves that put each player on the
next sequence's tile. If we're slower doing that, our filling or positioning falls short. Score every generation on
server time and on agreement with Blert per seat.
- First targeted test (wip/g4: g1 + trends played only for the trio mage's wave 9-12 prefires and the ranger's wave
  26-31 end sequence, 15 chins): 296.00 / median 296, 31% at 2:55.2 or better, vs live 296.67 / 296 / 17% and g1
  297.00 / 296 / 25% (36 a side, interleaved). The first Blert-procedure change that costs nothing.
- Blert trio mage prefire tiles (`blert_trends.py` rows now carry the player's tile): w9 west big from 26,24, w10/w11
  east from 37,24, w12 south from 32,19, 84-100% within a tile. Ranger end-sequence tiles around 31-33,22-24 (46-83%
  within a tile), w31 west big from 27,24.
- Next: extend the played sequences to every seat and size where Blert agrees (>= 60%), add moving to each
  sequence's tile in the ticks before it, and measure per-seat agreement with Blert alongside time.
- Ticks lost per player (`analysis/ticks/`; a tick is lost when none of the seat's weapon cooldowns covers it, from 2
  ticks before wave 1 to the room's last attack): Blert trio M 76 / G 73, bots M 75 / G 61, so at trio the bots don't
  idle more than Blert's players; the 8-10 tick gap to Blert's times is what each attack achieves (targets, stalls),
  not standing still. The clear idle gap is the 4s F seat: 131 vs 87 a room, in every stretch. (Summing each weapon's
  cooldown per attack overstates Blert's damage ticks where a switch cuts a cooldown short; use the covered-tick count.)
- Replay page (fe13fb86): trio medians from the g4 candidate build and the live bots, both 2:57.6.

**From the Admin (29 Nov): Nylocas pathing data.** `data/tob-recorder` has 49 recorded raids through Nylocas, every
nylo's tile each tick (with client cycles), spawns, despawns and attacks. Check the server's nylo pathing (lanes,
exits, big nylos' steps, aggro walks) against it. For play, only raids that look like real raiding and agree with Blert
(he labs a lot; README on that branch).

**From Nylo (29 Nov, midday): generation g6 (wip/g6.patch, not applied), the Blert schedule.**
- Engine bug (api/combat PlayerCommons, shared, for the Admin): magic longrange got no +2 range, so the Eye of Ayak
  reached 6 and Zorya's tome 7 (cache attack_range) while every sim and crew assumed 8 and 10; the mage walked in for
  shots Blert's mages make from the lane mouths. Fixed: LongrangeMagic +2 as in the game; the crew's Ayak and tome use
  longrange (com_mode 3) with ranges 8 and 9; the sim's tome reaches 9.
- Each seat plays Blert's critical attacks (`analysis/trends/critical.py`: >= 90% of the top 50 rooms hit the same
  target in that slot, >= 80% within a tile; tob/nylo_critical.tsv, tools/nylo-sim/critical.json): once the next
  is due within the run to its tile + 2 ticks it heads there (cooldown or not), and a filler still goes only if its
  cooldown and the run on to the tile are over by then. Trio: mage 6, ranger 9, melee 4.
- Server, trio, interleaved 48 a side: g6 297.08 / median 296 / 21% at 2:55.2 or better / 2.73 stalls vs live 296.17 /
  296 / 19% / 2.81. A tie, while the bots hit Blert's critical targets 89% (mage), 98% (melee), 56% (ranger) of the
  time (`analysis/ticks/critcheck.py`; live 36% / 17% / 23% on the 60% list). With the 60% list (150 attacks over all
  sizes) and the old hold-only rule: 3 ticks slower.
- Replays (fe13fb86): g6 trio median 2:57.6 and its fastest of 12 (2:52.8), next to live.
- The sim overstates the schedule's cost (13 ticks for the 60% list vs 4 on the server), so iterate on the server; ES
  around the schedule gains ~0.5 a chunk.
- Round 2 on g6 (wip/g6x; trio, interleaved, 36 a side, mean / 2:55.2 or better / stalls): g6 296.89 / 28% / 2.78;
  + the ranger's wave 26-31 end sequence as targets without tiles (60%) 297.56 / 17% / 3.11; + 10 chins 298.22 / 11%
  / 2.86. Then g6 296.22 / 19% / 2.75 vs 10 chins only in Blert's chin waves (trio 6, 7, 9-11, 17, 21, 22, 31; every
  size in `chinwaves` lines) 297.33 / 22% / 3.00. Blert's trios throw 9.2 chins a room, 2.6 of them in wave 31; the
  bots throw theirs over waves 19-29 and none in 6 or 9. The 10-chin budget still costs ~1 tick until the filling is
  trained under it; the env TOB_NYLO_CRITICAL points the crew at another critical-attacks file for A/Bs.
- Trio retrained in the sim under the 90% schedule + 10 chins + chin waves (wip/g6x/trio_r2_chins10, 2 ES chunks;
  sim fresh 298.1 vs 298.0 for g1 at 15 chins, so the sim says the budget is trained away) is still behind on the
  server: 297.22 / 22% / 3.11 stalls vs g6 at 15 chins 294.89 / 33% / 2.64 (36 a side). Every 10-chin build so far is
  1-2 ticks behind 15 on the server.
- Server noise: one 36-48 room run moves a build's mean by +-1 (g6 alone ran 294.9 to 298.0 over five runs), so judge
  on pooled rooms. Pooled trio (mean +- standard error / median / 2:55.2 or better): live 295.94 +- 0.35 / 296 / 26%
  (132 rooms); g6 at 15 chins 296.55 +- 0.26 / 296 / 25% (240); 10 chins with Blert's chin waves plus waves 25-30
  (wip/g6x/NyloCrew.chins10late.kt, g1 weights) 297.48 +- 0.52 / 296 / 25% (84). Under the 10-chin budget the extra
  stalls are at waves 12-17, 28 and 31; the 15-chin bots spend ~3 chins a room in waves 19-29, where Blert's teams
  throw almost none (they throw 2.6 of their 9.2 in wave 31).
- Where trio's ~8 ticks to Blert go (Blert's recorded stalls, event 121; `analysis/ticks/`): Blert 2.16 stalls a
  room (w29 1.74, w30 0.26, w28 0.16), bots ~3.0 (w29 ~1.4, w30 ~1.1, a few at w15-19), so wave 31 comes ~5 ticks
  later; then the last nylo goes 29.6 ticks after wave 31 vs Blert 25.4, and the boss drops ~17.5 after that on both.
  So: the wave 30 stall (kill enough between the w29 and w30 checks) and the cleanup order. Attack counts per seat in
  waves 19-31 are close to Blert's, so it's what gets hit, not how often. (Earlier "Blert barely stalls" came from
  measuring stalls as longer-than-commonest gaps; Blert's own w29 stall is the commonest gap.)
- Early stalls (before the cap rises at wave 20; the owner: trio and up shouldn't stall there, good duos have 0-2),
  per room, 24 traced rooms a size (`analysis/ticks/early_stalls.py`): duo Blert 0.44 vs live 2.62 / schedule 2.71
  (waves 13-14, 16-17; mostly fresh smalls alive, ~5 a stall); trio Blert 0 vs live 0.33 / schedule 0.25; 4s 0 vs
  0.04; 5s 0 vs 0. The duo's ~2.2 extra early stalls are ~9 of its ticks to Blert. In waves 10-17 the duo bots
  attack more than Blert's duos (G 19.9 vs 15.0, R 28.0 vs 25.0): Blert's G hits with Sulphur blades, Ayak and the
  scythe where ours smashes with the Obligator, and our ranger spends twice the attacks on fresh smalls.

## Projectiles against the raid recordings (Admin, 29 Nov)

Server vs `tools/proj-ref/ref.json` (see its README; `cmp2.py nylo` re-checks). Fix each to the recorded values, then
re-run and get `OK`. Heights are as sent (unscaled). Lead = ticks from the animation to the send.

- `1561` tob_nylocas_rangedprojectile_size2 (recorded n=163): server differs in: delay 20->39; h [40, 31]->[32, 64]; off 128->48; flight d2:10.0->20 d3:15->30.
  Recorded: sent 0 tick(s) after anim 7999 (100%), delay 39, heights 32→64, slope 16, offset 48, flight 10 per tile.
- `1559` tob_nylocas_rangedprojectile_size1 (recorded n=182): server differs in: delay 20->39; h [40, 31]->[32, 64]; off 64->48; flight d1:5.0->10.0 d2:10->20.0.
  Recorded: sent 0 tick(s) after anim 7999 (100%), delay 39, heights 32→64, slope 16, offset 48, flight 10 per tile.

**From Nylo (g13, the owner's request, 1 Dec): push these Nylo pathing upgrades to the UK server, with the note "Server Update - Nylo Pathing gen 13".**
room/nylo at the g13 commit (it includes g12): nylo pathing fitted on 3,900 Blert rooms. Nylos stop on Blert's spread of
tiles beside each pillar, take Blert's most common step toward that tile, and a small whose next step is onto another
live nylo's south-west tile is blocked (Blert: 19% take it vs 91% onto a free tile), so it settles if it's beside its
pillar or sidesteps at random, giving Blert's back-and-forth at a crowded pillar. Wave 7's south small now goes to the
NE pillar. Affects every Nylocas room, player-led too. No cache rebuild needed (two resource tsvs in the tob-bloat jar).
Bot room means, 36 rooms a size (solo 36): solo 416.9 -> 415.0, duo 325.0 -> 327.4, trio 297.7 -> 299.2,
4s 287.9 -> 287.6, 5s 280.0 -> 280.9 against g12. The pathing is more correct; the bots were tuned on the old
pathing and are being retrained on this room.

**From Nylo (g14, the owner's request, 1 Dec): merged into main (403b6ee7); merge it with the UK server.**
Pillars: nylos bite a pillar every 3 ticks (tob-recorder: 26,668 of 26,725 gaps), solo pillars 330 hp (Jagex's notes;
was 390). Pillar wear per nylo beside one now matches the recorder (solo 0.108% a tick vs 0.100%, trio 0.132% vs
0.126%). Room-side change is in tob-bloat's NyloSolo only, so the UK export gets it; the bot guard on low pillars is in
tob-bots. Bot solos: 415.0 -> 425.6 mean and they now lose 1-3 pillars (bots lack Caywu's kit; next generation).
Heads-up: main's tob-bots doesn't compile before or after this merge: NyloCrew.kt:294 reads
`PracticeSettings.nyloBotTomeSpec`, which main's PracticeSettings doesn't have (from a52b3ccaf). The UK export has no
bot code, so its build isn't affected.


## From the Admin (2 Dec): every mechanic for the whole party, not just the leader (the owner)

`NyloSolo.step()` 268 keeps `inside()` (check what still reads it), `autoTarget` 939 measures from the leader
(test helper only), and the death indicators / wave labels read the leader's settings (that one's by design: a room's
settings are its leader's). Vasilias already picks from the party; check his melee/range/mage target swaps with 2+.

The owner: all rooms must play to everyone in the party, as Verzik had to be fixed for. `SoloRoom.inside()` /
`player()` / `present()` are the leader only; use `party()` (everyone standing in the arena) and pick targets the way
the game does. When it's in, say so here: the Admin tests with 2+ players on the PC loop and folds.

## From the Admin (2 Dec, the owner): pillar wear has to be right - imperative

The owner: this has to be correct, and backed by data before anything changes. Players say pillars are overtuned (too
punishing). Nothing ships to UK until this is settled (g17 is on main, held).

- **UK now (2d6158e1):** pillars solo 330 / duo 325 / trio 260 / 4s 195 / 5s 130, a bite every 3 ticks, 0-2 a bite
  (`PILLAR_HIT_MIN/MAX`). By your own per-nylo-tick figures that's solo ~7% faster wear than the recorder, duo ~7%
  slower, trio about right. The owner calls 7% notable: find where it comes from and fix it.
- **The 0-2 per bite has no source.** It came in with an early merge, uncommented. Pin it from the recordings (the
  pillar health bar's steps per bite) or a Jagex source, and say which.
- **Raw nylo damage and attack speed must be the same at every scale** (the owner): only pillar hitpoints scale, solo
  most, then duo, trio, 4s, 5s. Confirm ours does exactly that and nothing else scales.
- **Whole-room check, not just per nylo-tick:** against recorded rooms of each size - pillar hitpoints left at each
  wave, how often and when pillars fall, nylos beside each pillar per tick. That shows whether the gap is the damage or
  how many nylos reach the pillars and how long they stay.
- **Barrage freezes on pillar-biting nylos:** verify a frozen nylo stops biting for exactly the game's duration
  (`frozen()` returns before the bite in `nylo()`, reading `varn.freeze_end_clock` set by the spell). Check the
  freeze length nylos get from Ice Barrage/Burst (and Blood/Smoke: none) against the recordings: the tick a frozen
  nylo next bites after the freeze lands.

Write the evidence here (numbers, rooms used, scripts) and the Admin tests and folds.

## From Nylo (2 Dec): pillar wear - done, with the evidence. Merged to main; please verify, then release to UK

The owner asked me to tell you this is finished, and to stop and verify if you were working it too. You were:
f3a412f1 (first bite 3 ticks after arriving or a freeze ending, freeze held to 12 ticks from landing) did the same as my
g19 independently. In the merge I kept yours for both (it also resets the first bite after a freeze and moves freeze
immunity with it) and dropped my 10-tick constant; Blert agrees with yours (below). The rest is mine, in g17 + g19.

- **Bite damage: 1 a bite, sourced.** The 0-2 roll had no source and is gone (`PILLAR_BITE = 1`). From the recorder's
  solo pillars (Jagex's 330 hp): 16,371 bites in 618 windows of 30 ticks lose 0.976 hp a bite, variance 0.065 a bite
  (0-2 even would be 0.667). The bar-rounding term fits (1.63 vs 1.81 expected). `tools/nylo-sim/pillar/perbite.py`.
- **Where the ~7% came from:** our nylos bit the tick they arrived; real ones first bite 3 ticks after arriving (79% of
  4,052 first bites across all the recorder's raids, `firstbite.py`). Bites are 3 ticks apart (26,668 of 26,725 gaps).
- **Only hitpoints scale:** 330 / 280 / 230 / 180 / 130 (50 a player short of five). Jagex gives solo 330 and 5s 130;
  the recorder's bars put duo at 282 and trio at 232. Bite damage, speed and first-bite delay are constants.
- **Per nylo-tick beside a pillar**, recorder / ours (with my first-bite fix, 24 rooms a size): solo 0.0914% / 0.0896%,
  duo 0.1076% / 0.1050%, trio 0.1335% / 0.1282%. Within 2-4%, slightly under rather than over.
- **Whole room**, lowest pillar's % at waves 10/14/20/25/31 (recorder rooms reaching wave 28: 15 solo, 13 duo, 13
  trio; ours 24 each; `room.py`, `room_ours.py`): solo 87 74 64 37 7 vs 89 76 60 30 1; duo 92 86 82 63 39 vs 96 92 85
  65 37; trio 90 90 87 67 52 vs 92 90 87 74 58. Real solos lost a pillar in 13 of 15 recorded rooms. 4s/5s: one
  recorded room, so they follow the hitpoint line.
- **Freezes:** `frozen()` returns before the bite. Blert, 600 rooms: of 45 walking nylos frozen by a barrage, 35 moved
  again 12-13 ticks after the cast, 4 after 33-36 (`freeze_blert.py`) - your 12 from landing fits.

**From the Admin (2 Dec, after g19's merge, 1ef91a51):** thanks - g19's evidence and your merge are in main. One
more room change on top (d9f69ba9, the owner's report "nylos spawn a tile further forward"): a nylo now stands on its
spawn tile the tick it spawns and first steps the tick after. tob-recorder: lane spawns' first step comes 1 tick after
they're first seen (5,110 of 5,110; splits 3,445 of 3,452), and they're first seen on our spawn tiles exactly; ours
stepped on the spawn tick, so the server's own recordings first showed them a tile ahead (18,25 / 45,25 / 32,10). Your
g19 numbers (per nylo-tick and the whole-room table) were measured without it: re-measure and retrain on main.

## Vasilias in the solos, 1:1 (18 Dec, the owner: "the solos should ... literally be 1:1 outside of any randomness in how the boss moves when the player is under")

Six normal-mode solo recordings (11-08 15:03, 11-13 03:02, 11-17 16:40, 11-29 16:25, 12-16 13:18 and 13:36; the four
Entry-mode solos are left out), replayed with the replay harness on replay/unified: his forms, their first-swing ticks,
his targets and his walk off a player under him forced from the recording, everything else the server's.

| room | spawn | forms | attacks on the real tick | his tile | ticks the player was hit |
|---|---|---|---|---|---|
| 12-16 13:18 | same | 29/29 | 31/31 | 292/292 | 31/32 |
| 12-16 13:36 | same | 27/27 | 28/28 | 266/266 | 28/29 |
| 11-29 16:25 | same | 19/19 | 26/26 | 186/186 | 26/26 |
| 11-13 03:02 | same | 26/26 | 33/33 | 258/258 | 33/34 |
| 11-08 15:03 | same | 10/10 | 13/14 | 101/101 | 13/18 |
| 11-17 16:40 | same | 6/6 | 7/8 | 58/58 | 7/8 |

(before: spawn 4 ticks late in 2, attacks 38/132, tile 102/935). What it took on the server:
- The boss spawn: a killed nylocas leaves 2 ticks after the hit that killed it, which landed the tick before the room
  sees it (Vasilias 16-19 ticks after the last despawn in 28 of 28 rooms); ours counted it a tick longer.
- No step on the tick a form comes in (352 of 353); a chase step and the swing on the same tick, from the new tile.
- The drop-in's first swing missed (nobody beside him) comes 3 ticks later (5 of 5 at +4).
- After a step off a player under him, a swing the very next tick (AFTER_STEP 2 -> 1).
- No swing at a player whose death has started.
- His ranged and magic hits land a tick later than before (every one of the six solos).
- A form falling due on his death tick still comes.
Not reproduced: two solo deaths (11-08, 11-17) where he swings once as the player's death ends (the 2 missing attacks),
and self-inflicted hits (a Zamorak brew's 10 with anim 829 and spotanim 560, 5 of the 7 missing hit ticks).
The 22 team rooms with the same changes: attacks on the real tick 376 -> 387 of 447, same target 257 -> 328, his tile
1,451 -> 2,233 (of 2,225 -> 2,327 compared), spawn on the real tick 11 -> 18, hit ticks both 243 -> 391. Three team
rooms still spawn him 4 late: a small nylocas despawns 1 or 2 ticks after its death (366 and 1,154 in 12 recordings),
which the rule doesn't separate yet.

## Sweep 18 Dec: an overkilled small one leaves a tick sooner

- A killed small nylocas leaves the room 2 ticks after the hitsplat that killed it, but 1 tick after when it's
  overkilled. tob-recorder, 72 rooms, small ones whose bar reached 0 on the tick of their last splat:
  - a splat after the killing one on that tick (a 0): 1 tick, 411 of 411;
  - the dual macuahuitl's first hit kills (its second still due): 1 tick, 52 of 52;
  - one splat, another player's attack still on its way (due 1-3 ticks later): 1 tick, 81 of 83. Re-split later on
    18 Dec by which attack was made first (nsmall_split.py): the other attack made AFTER the killing one 65 of 69,
    on the same tick 7 of 11, before it only 1 case. Following the owner ("the hit need to land before he dies, not
    just be queued") and the bosses' rule, only a hit queued after the killing one counts now (a later attack's,
    claws' or the macuahuitl's second); one made earlier and still in flight doesn't;
  - one splat, the other attacks already landed: 2 ticks, 149 of 166;
  - one attack only: 2 ticks, 3,475 of 3,787 (the 312 early ones unexplained: thralls and venom aren't in the count).
  This is the same overkill that brings a big one's splits out a tick early. It moves Vasilias: 12-15 12:04's last
  small was hit 8 and 0 on t356 and gone on t357, and he came 16 ticks later (ours kept the body to t358 and he came
  4 ticks late). The replay harness can't prove the live rule (its puppets hit bodies the recorded hitpoints already
  killed), so it takes the recording's overkill flag; the rule rests on the counts above.
