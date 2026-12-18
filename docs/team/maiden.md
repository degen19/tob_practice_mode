# Maiden

**Files:**
- `solo/MaidenSolo.kt`: the room;
- `solo/MaidenCrew.kt`: the bot crew, trios and 4s;
- `bloat/maiden/*`: the sim engine and plans the crew follows;
- `bloat/VMaidenScript.kt`: `::simmaiden` and the self-test.

**Test:** `tools/bot-batch` with `maiden` (12 trios at a time; `TOB_TRIO_SIZE=4` for 4s). Read traced logs with
`maiden_check.py`. Blert's top 50 trio Maiden rooms are in `tools/blert/blert-top.tgz`.

## Rules the owner has stated

- **Nobody loses a tick:**
  - the ranger and melee swing on the same tick;
  - the mage's tbow and barrages go 2 ticks after theirs (Blert: 216 of 221);
  - fix the causes;
  - the catch-up hits (4-tick claws, 3-tick or 2-tick blowpipe) are only a safety net;
  - none of this matters after the 30s proc.
- **Freezers tbow from their usual range** (mage and mfrz), never from up close: close, the barrage projectile lands
  too soon and breaks freezes.
- **30s with a 1 or 2 missing:** the mage loses a tick noticing, barrages the clump, then ZCBs.
- **Preloads go on a clump,** not a lone floating crab.
- **No melee rushing an unfreezeable crab on spawn.** It waits until the crab is close to Maiden, for the cleave hit,
  unless that would push back a necessary Dinh's.
- **Freezers never stand in blood or path,** and never lose ticks to blood.

## Open

- **Remaining lost ticks:** a DPS waiting on its Dinh's crab away from Maiden, and blood dodges on the swing tick.
  Swinging first and stepping off after cost leaks, so it was reverted. The real fix is pre-dodging to tiles the blood
  won't hit.
- **The mfrz's tick in 4s:** check it against Blert's top 4s.
- **The mage walking in** for a freeze that's then cancelled: the root cause of most close tbows.

**From the Admin (d9e87e8, held):** the 4s Dinh's line-up was slower in the Admin's interleaved A/B, 48 4s rooms a
side, same machine: main 119.0 mean, 2.31 leaks a room; d9e87e8 (merged on main) 121.8, 2.94. Slower in 3 of 4
rounds. Find what the line-up costs (the walk to the tile on the cooldown, or the S1 scythe it skips) and push again.
Note: rebase on main first; your branch predates the lobby's cache entries (`enum.tob_lobby_edges`) and won't boot on
a cache built from main.

**From the Admin (9c561d1 + e9238f4, live in deploy119):** shipped (behaviour the owner asked for). In the Admin's
48-room trio A/B the merged build's leaks went 3.27 -> 3.56 (median 127 both); worth a look for where the extra leak
comes from, now that every room's barrier holds the player the tick they pass (e9238f4).

**From the Admin (deploy124, 0a83cc4 live):** shipped as the owner's option 2. The Admin's interleaved 4s A/B, 24 rooms a side: median 117 -> 117, mean 117.3 -> 118.7, leaks 2.00 -> 2.58 (your 48: 119.9 -> 116.2, 2.42 -> 2.02). Not reproduced here; worth a second look at the leaks.

## Projectiles against the raid recordings (Admin, 29 Nov)

Server vs `tools/proj-ref/ref.json` (see its README; `cmp2.py maiden` re-checks). Fix each to the recorded values, then
re-run and get `OK`. Heights are as sent (unscaled). Lead = ticks from the animation to the send.

- `1577` maiden_shadow_proj (recorded n=3573): server differs in: delay 41->109; off 384->11; flight d3:79->30.0 d4:79.0->40.0 d9:139.0->90.
  Recorded: sent 0 tick(s) after anim 8092 (100%), delay 109, heights 0→0, slope 0, offset 11, flight 10 per tile.
- `1578` maiden_blood_proj (recorded n=3558): server differs in: delay 41->45; h [110, 0]->[163, 0]; slope 40->15; off 0->11; flight d3:19.0->45 d4:79->60 d5:64.0->60 d6:109->90 d11:184.0->165 d12:199->180.0.
  Recorded: sent 0 tick(s) after anim 8091 (100%), delay 45, heights 163→0, slope 15, offset 11, flight 15 per tile for 61%; the rest is a second population, split it before fixing.

## Barrier hold (Admin, 29 Nov) - done in ad9d76f, live
Your PASS_TICKS read was right and matches the raid recordings (640 of 790 crossings; Maiden 484/565). Players now
hold 2 ticks (`SoloBarrier.pass`). Bots (`noAsk`) keep `BOT_PASS_TICKS = 1`, because with 2 your crew's first
proc moved 36 -> 41 (their walk-in is tuned on the old hold). To finish: retune the crew's walk-in for a 2-tick
hold, set `BOT_PASS_TICKS = 2` (or drop it), and check the bots stay on Blert's ticks 0-3 (3184 / 3184 / 3182 / 3180).

## Projectiles vs the raid recordings - Admin, 29 Nov (f782aff, live)
Shadow: done (109 cycles on, 10 a tile from her middle; its arrival rounded down is your Blert hit tick already).
Blood: drawn as recorded (163, slope 15, offset 11, start 20 at players / 45 at extra tiles). **Open for you:** in the
game the aimed blood arrives exactly 20 + 15 cycles a tile from her middle (1,767 throws); our splat ticks are
`BLOOD_LAND + ceil(edge * 3 / 5)`, so the projectile and the splat can sit a tick apart. Note solo-room ticks run
before movement and `later(n)` fires n-1 ticks on (docs/team/admin.md lessons) when you compare.

## Bots cross barriers exactly as players - the owner, 29 Nov 22:11 ("they effectively need to be players")
Required: bots get the player's 2-tick hold and animation (`SoloBarrier.pass`: drop `BOT_PASS_TICKS`; also
`MaidenLiveRoom.PASS_TICKS = 1`), and still land on Blert's ticks. The Admin's start: `tools/proj-ref/bots-barrier-hold.patch`
(hold 2 for everyone, and `stepRoute` keeps a click that a hold hasn't let move yet, up to 2 ticks, as a player's
click is kept - before, the crew threw the route away on the next tick). Measured with it (solo trio, 2 rooms): the
crew still first moves on room tick 9 (x 3184 until then), procs 36/61/86 -> 46-51/71/96, kill 118-122 -> 134. So the
walk-in is tuned on the old hold somewhere; retune it so the crew keeps Blert's ticks with the 2-tick hold, then ship.

## From the owner (30 Nov 17:43, via Admin): stalls hold movement at Maiden too
SBS (and the other stalls: NPC Contact, commorb, humidify, hunter kit) now stop you moving in Maiden's room as at
Bloat (`SoloRaidScript.STALL_ROOMS`, `StallRules`). Check your bots' SBS barrage pathing still works with that.

## For the Admin: 4s freeze practice split (the owner, 1 Dec) - release after the build is fixed
The owner's ask: "Notify admin to release this after fixing build." Main at 032249e5 doesn't compile
(`SoloRaidScript.kt:136`, `::setprayer` calls the internal `statMap.getBaseLevel`), so this branch's freeze-practice
commit isn't compiled or tested here. Once main builds, build it, try both 4s choices in the tomato's Maiden freeze
practice, and ship it.
- The splits are N1 + S2, or S1 + N2 + the 3s and 4s; the bot freezes the other one. Choosing S1 and N2 gave the bot
  N1, S2 and every 3 and 4 (the owner's video: it barraged the 3s and 4s as they came in).
- `MaidenSolo.BOT_FREEZES_FOR_S1_N2` is now just N1 and S2. The menu names both sides
  (`RottenTomatoScript.kt`, a shared file: three menu strings).


## From the Admin (2 Dec): every mechanic for the whole party, not just the leader (the owner)

Maiden targets via `target(party)` and her blood throw covers every player plus three on the furthest: looks
right. Check with 2+ real players: the auto's target, the drained stats, blood spawns' trails, and the freeze
practice keeping everyone's hitpoints.

The owner: all rooms must play to everyone in the party, as Verzik had to be fixed for. `SoloRoom.inside()` /
`player()` / `present()` are the leader only; use `party()` (everyone standing in the arena) and pick targets the way
the game does. When it's in, say so here: the Admin tests with 2+ players on the PC loop and folds.

## From replay (17 Dec): the raid recordings replayed through the room

Script: `tools/room-replay/rooms_run.sh Maiden <recordings>` (or `maiden_run.sh`): every raid recording's Maiden room
(the friend's, `.runelite/tob-recorder`, 28 rooms whose start was recorded: 21 fours, 2 trios, 1 duo, 5 solos) replayed
on a test server in one boot, one bot team per room standing where the players stood each tick, with her health bar,
crab sets and spots, blood throws and their extra splats, blood spawn rises and walks, crab kills and freezes forced
from the recording; `maiden_compare.py` then diffs the room tick by tick.
1. **Her auto's hit tick** (fixed). Every recorded shadow ends 109 + 10 cycles a tile from her middle, and the hit
   shows on the tick it arrives, rounded down (202 of 210 hits). Ours was 4 + (tiles from her edge - 1) / 3, a tick
   early at 5 and 11-12 tiles from her middle (replay: 25 + 3 hits a tick early). Now it's the arrival tick.
2. **Her death** (fixed). Recorded (23 of 25 rooms; the other two all a tick later): the killing hit's tick she turns
   into her dying form (`npc.tob_maiden_dying_a`) and every crab still up plays its melt; her death animation the next
   tick; the crabs gone a tick after that, as her blood spawns play their death (gone 3 ticks on); her second form and
   animation 3 ticks after the first; she's gone and the wave's complete message comes 7 ticks after the first
   (duration = kill tick + 8, 25 of 25 chat lines). Ours: no dying form, crabs and spawns gone at once, second animation
   at +5, gone at +9 and complete at +8 (a tick long on the room time). Replay after: 20 of 22 deaths on every tick (the
   two a tick late in the recording).
   18 Dec sweep, 167 rooms: the above is the overkilled case (another hit lands on her emptied bar on the killing
   tick and shows 0: dying form that tick, death animation +1, second +4, gone +8; 132 of 133). Not overkilled,
   all of it comes a tick later (form +1, animation +2, second +5, gone +9; 33 of 34; a hit landing on that extra
   tick shows 0). `MaidenSolo.land` / `step` (`emptiedOn`). Replays force the recorded death tick, so this rests on
   the counts (`md_death2.py`, `md_death4.py` in the sweep notes).
3. **Crabs first seen a tile out** (fixed). In 4 of 28 rooms every crab of a set is first seen a tile further out than
   its spot (+1 x, and +1 / -1 z north / south), on the spot a tick later and a tick behind all the way in (64 of 64
   such crabs have a lower npc index than her; none of 656 with a higher one: the game spawns them out there and an
   npc after her in its list takes its first step on the spawn tick). Ours always came in on the spot. Now a crab whose
   slot is below hers starts a tile out. Replay: crab tiles 16,194 / 17,433 crab-ticks before, 17,713 / 17,713 after
   (with the crabs' kills and freeze holds forced; every step they take is the plain diagonal-first step at her
   south-west tile, 6,864 of 6,864 offline).
4. **Her blood aims at everyone** (checked, no change). The replay's open question was why she seemed to aim at only
   82% of players (most of the misses directly north, south or west of her). It's the recordings, not her: in the 10
   rooms whose recording has the blood projectiles in it, every player in the arena on the tick before a throw got
   an aimed splat on their tile, 128 of 128 (50 of 50 north, south or west of her). The 27 rooms recorded without the
   projectiles have only the splat graphics, and there none shows on a tile west of her east edge (0 of 53) while
   east of it 159 of 167 do. Ours aims at every player, as she does. Script: `maiden_facts.py` over the recordings,
   throws (anim 8091) against the players' tiles on the tick before, split by whether the room has blood projectiles.
5. **Her auto's hit a tick early** (fixed, corrects item 1). The replay's `roomreplay hurt` lines and our own room
   recordings (`.data/recordings`) read the players' hitpoints at the start of the next tick, before that tick's hits
   land, so every hit showed a tick after it landed: a hit queued in a room's turn lands in that tick's player turn,
   and a room action held `later(n)` runs n - 1 ticks on. Item 1 was checked on those stamps, so her auto (`later(lands)`
   then a hit) really landed a tick before her shadow arrives. Both stamps are now taken at the tick's end (`266f7ce7`;
   the replay crew's in the harness), and the hit is held to the arrival tick (`later(lands + 1)`; the bots' `autos`
   cycle is the landing tick). Replay, 28 rooms, the players' damage ticks against the recordings' 570: on the same tick
   105 and a tick early 373 before, 416 and 62 after; her 513 attacks still on the real tick and target.
