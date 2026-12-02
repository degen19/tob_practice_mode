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
