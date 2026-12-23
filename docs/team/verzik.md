# Verzik

**Files:**
- `solo/VerzikSolo.kt`: the room (P1 to P3 and the transitions);
- `bloat/VVerzikScript.kt`: the practice commands - `::simverzik [2-5] [median | top10 | slow | fail | time | seed vN]`
  plays one of verzikSim's raids, `::simverzik blert <2-5> [rank]` one of Blert's 50 fastest; `VERZIK_SELFTEST` runs them
  headless and logs tile and hitpoint drift; `VERZIK_FX=1` traces every effect with its tick;
- `bloat/verzik/VerzikReplayRoom.kt`: the room both play in; `VerzikReplays.kt`: the raids;
  `VerzikLooks.kt`: how her room looks and sounds; `bloat/BlertLooks.kt`: a bot's attack as combat shows it;
- `resources/verzik/`: `blert.json.gz` (Blert's rooms, `tools/blert/verzik.py export`); `sim.json.gz` (300 sim raids
  a scale: `VERZIKSIM=<sim> node solve.mjs <n>`, `node vexport.mjs <n> 300 /tmp/verzik<n>.json.gz`, then
  `node simreplay.mjs blert.json.gz <tools/blert/defs> sim.json.gz 2=... 3=... 4=... 5=...`); `cfgs<n>.json`, the
  chart template's setup with the solver's P1 per scale. A sim raid's movement comes from a Blert raid of its scale,
  time-warped phase by phase onto the sim's; its attacks, her attacks and hitpoints are the sim's.

**verzikSim.JS** (`degen19/verzikSim.JS`) is the Verzik sim: Monte Carlo, 2–5 man, an optimizer and solver, and the
chart template. Read its `HANDOFF.md`, `README.md` and `CONVENTIONS.md`.
- Its main branch is the live site: push only when the owner says "push".
- Verzik 2–5 man behaviour stays as it is unless the owner asks.
- "Success" means killed before the fail round.

**Rules from the owner:**
- P2 reds (the R-numbered ones) are Verzik terms only. Don't use them for other rooms.
- HP: verzikSim's values are right (P2/P3 3500 / 3062 / 2625 by scale). Blert's are provably wrong; the replay puts
  Blert's hitpoints on our scale.
- "Success" stays a kill within the reds' fail round, counted as X downs per scale (set in the lobby). Raids that fail
  will carry on to the kill, here and in verzikSim.
- Spec procedures vary by team and get built in the lobby.
- P2 crab popping: the sim assumes a set Boak pattern per side; real teams end it early or pop the purple sooner
  depending on the crabs' spawns and aggro. Model it from Blert, then bring it back to the sim.
- Animations and sounds have to feel 1:1.

**When the owner's away** (no answer within an hour, for the next two weeks from 2026-11-27): model the other scales
from Blert and build the PPO learner to optimize the room at each scale.

**P2 crabs (`tools/blert/verzik_crabs.py`, 3-5 man):**
- 2-3 nylocas a raid; they pop at 10-13 ticks old (911 of 923 are never attacked). The purple is always blowpiped,
  dead at 13-15 ticks old; the first blowpipe comes a median 14 ticks after her purple attack.
- A purple costs each melee player a median 1 tick (mean 1.3-1.4) on either side. By where the player's next swing
  falls (ticks after her purple attack): due on 1 -> 3 lost, on 2 -> 2, on 3 -> 1 (most teams: 89-121 of ~150).
- verzikSim's Boak blocks give the same cost for West once Blert's attack tick is taken as the sim's tick -2
  (3 / 2 / 1); East gives 2 / 1 / 1 where real players lose 3 / 2 / 1. To settle: which tick Blert's NPC attack is in
  the sim's count, then East's blocks.

**The sim's setup vs Blert:** the chart template has no purple DC at 5s (and the other scales' solved setups the
same), so in the sim the purple heals her every 4 ticks until reds (~160 HP); every top Blert team blowpipes it dead
13-15 ticks after it lands. That's the lobby's procedure to set.

**Learner (verzikSim `room/verzik`, `cli/learn.mjs`):** a policy-gradient learner over the optimizer's chart inputs
(death-charge owners, Boak sides, East bounce tech, amulets, East patterns), reward -end for a kill and -1000 for a
fail. On each scale's template setup (256 fresh raids): 2s kills 36 -> 73, median 581 -> 548; 3s 7 -> 10, 337 -> 326;
4s 121 -> 116, 301 -> 295; 5s 214 -> 216, 285 -> 279 (Blert's top-50 medians 541.5 / 332 / 298.5 / 289). Most of it
is the death charges the template leaves unset. Next: the lobby's procedures as its start, its inputs widened (P1
chart, thresholds), fails that carry on to the kill.

**What Blert shows (`tools/blert`, top 50 per scale):**
- Her P1 blast and her P2 spark both hurt 2 ticks after her attack (537 of 566, 320 of 345).
- Her death: Blert seldom has the tick her hitpoints reach 0; P1 dies 4 ticks before her climb-down form, P2 and P3 2
  ticks before the next form (every raid).
- 911 of 923 P2/P3 nylocas are never attacked: they turn (detonate animation, 2 ticks) and pop.
- The P2 kill comes within 44 ticks of the reds in all top 4s and 5s, 21 of 50 trios, no duos.

**Bugs from the owner's first look at `::verzik blert` (04d9848), and their state:**
1. P1 tile: she was the size-1 `verzik_initial_quickstart` transmogged into P1, so her model sat west of the throne.
   Now each form is a new NPC of its own size; the start form is `verzik_initial` (size 5) at Blert's tile. Checked:
   size 5 at 3166,4323 on the 5x4 throne (3166,4324). The real raid (the 4s WR clip) shows the second cause: her
   seated forms are drawn in their own throne, so the empty throne (`tob_verzik_throne_visible`) must be hidden
   until she climbs down; it was left visible (the solo room sets it at its start), so two thrones showed. The replay
   now hides it until her climb-down form. The solo room has the same bug (to port once the replay is confirmed).
2. P1 orb: the real raid frame by frame: she winds up, the orb leaves her hands ~1.5 ticks in (45 client cycles),
   high, and lands ~2.3 ticks in (70), as Blert's +2 hurt. Checked: every orb lands on the tick the recorded player
   hitpoints drop.
3. P1 death / transition: her death animation now plays when she dies (4 ticks before the climb-down form), and every
   form comes in as a new NPC on Blert's tile. Checked: NPC drift 0 on 8 raids, her 3 deaths each raid.
4. Dawnbringer on the floor: from each Blert drop to its pick-up, on Blert's tile. Checked against the recorded drops.
5. Hitsplats on her: each hit landing that tick its own splat (weapon hit delays from verzikSim; a scythe's 4:2:1, a
   Dawnbringer spec's recorded damage), others' tint. Checked: splats add up to each tick's recorded damage.
6. Hitsplats on players: from the recorded hitpoints (Blert has them for the players who recorded).
7. Reds' spawn: `elemental_spawn` on their first tick (was a tick late); the purple climbs out (`tob_spider_tank_spawn`).
8. Nylocas deaths: turn for 2 ticks (detonate animation), then pop on Blert's tick; killed ones pivot, then pop.
9. P2 shield: `verzik_phase2_poisonaura` was the wrong graphic (the owner: no green blob). Taken off; the real raid's
   pale swirl at reds comes with her heal animation (`verzik_phase2_heal`, 10 ticks), which plays.
10. Webs: the solo room's volleys while she spins (Blert doesn't record webs), web NPC and loc for 30 ticks.
11. Under her during webs: her tiles block players for the spin. Checked: 49 tiles flagged.
- The owner has a few more to send.

**Bugs from the owner's look at `::verzik 4 median` (sim raids), and their state:**
1. P2 attack animations at the start: the replay played `verzik_phase2_spawn` (14 ticks) on her P2 form, over her
   first attacks. That rise belongs to her climb-down form (`verzik_phase1_to2_transition` has it as its stand and
   walk animation; Blert: that form 13 ticks, P2 comes in ready). Taken off the P2 form (the solo room has the same).
2. Non-purple nylos (reds) not showing their spawn: they died in the sim export 40 ticks after reds, before P2
   ended. Blert: reds live till she goes into her P2-to-P3 form (443 of 444 within 3 ticks). They now do.
3. Green blob in the shield: see 9 above.
4. P2 ranged attacks landing late: the urn flew for 6 ticks. The 4s WR clip, frame by frame: it leaves her ~0.5
   tick into her cast and splashes on its tile ~1.7 ticks after; it now leaves at 15 client cycles and lands at 60
   (2 ticks). (Blert's player hitpoints mostly drop 6 ticks after her attack - 356 of 829 - so its damage tick is
   not the splash; the sim doesn't model the urn's damage.) Also in the clip, at every P2 attack: a pale dome at her
   feet; not identified in the cache yet.
5. P3 animations at the start / P3 death: the sim raid ended its playback on the kill tick, so the death bat (2 ticks
   later) never came and she held her death animation. Playback now runs to her last form.
6. No player hitpoints, splats or orbs: the sim export carried no player hitpoints. It now takes them from the
   sim's log (every hit, brew and shark) - splats and hitpoint bars follow - and the Theatre's HUD opens for whoever
   watches: the party's orbs top left and her bar top centre.
7. Start of P2 / scythes from a distance / afk: players stood where a Blert team stood at that moment, not where the
   sim's attacks need them. Now: in P2 each player has a rest tile a step out from her swing tile (the template's
   tiles), steps in on the tick they swing and straight back out; at reds they stand beside the crab or her they hit
   next; in P3 they keep their place round her and step beside her to swing. Every melee swing is from a tile beside
   what it hits (not diagonal; a halberd two tiles): out of reach 11,390 -> 62 of 189,107 swings across the four
   scales' 300 raids each.
8. Dawnbringer: it now goes down on the floor where the holder stands (2 ticks after their last spec, or just before
   the next holder's first), the next holder already standing on that tile picks it up a tick later, and nobody leaves
   the tile until they're done with it. The last holder's goes when P1 dies. Every pick-up is on its holder's tile.
9. Eating and drinking: the sim's brews, restores, surges and sharks per player (the sim's supplies, the same for
   every player) play `human_eat` with the drink or eat sound, on ticks they don't attack. Spec transfers play the
   Lunar cast (4411) with Energy Transfer's graphic (734) on the target.

**The owner's second look at sim raids (150170d), and their state:**
1. P1 Dawnbringer: everyone with a Dawnbringer turn still to come stands on her centre tile (south of her middle) the
   whole of P1 till their last turn is done; then they step off. Players with no turn never stand there.
2. P1 orb from her lap: it left 140 high; now 70.
3. P2 3 on / 1 off: they stood a step out and came in only to swing. Now they stand beside her and step out only on
   the tick she attacks (her bounce), unless they swing on it (a chance). Reds: they stay beside her or their crab.
4. Purple popping: the sim's setups had no purple DC (the purple healed her ~17 times a raid). P1 is now the purple
   DC at every scale (cfgs2-5.json); the sim blowpipes it dead 11-15 ticks after it lands, as Blert's teams do.
   The sim's 300 raids per scale, before -> after: 2s kills 36 -> 47, median 579 -> 548; 3s 7 -> 8, 333 -> 329;
   4s 156 -> 132, 303 -> 294; 5s 237 -> 239, 284 -> 280. (4s: fewer kills, faster ones; the purple DC's lost
   scythes. For the lobby to set.)
5. Dodging crabs: from her purple attack till the purple and the nylocas that come with it are gone, everyone moves
   tick for tick as the Blert team did (its Boak, its dodges, its blowpiper's walk), the nylocas with them; the
   template's blowpiper plays the sim's purple DC, its tank the sim's tank.
6. P3 attack animations: the sim's P3 attacks have no target, and the replay played no animation without one - her
   P3 ranged and magic never animated. They now go at the sim's tank (a bolt at every player, as the real attack),
   and she faces the tank through P3.
7. Players turning to her: each player keeps facing what they last hit (her current form, or her when their crab
   is gone).
8. Webs: players now dodge them as real teams do (the owner; Blert: 3,324 of 3,515 web swings from the middle tile
   of a side, 5 ticks apart, mostly south-west-north-east): each swing from the middle of the next side round her
   (the way their template player went), off round to the next straight after. A swing the sim brings early (a
   claw that didn't last-hit, a halberd that didn't kill) comes from the tile on the way that reaches her (a corner
   tile): over the 1,200 sim raids 6,899 of 8,326 web swings from a middle tile. A web never lands on a tile a
   player will stand on while it's up.
   The round is tick-perfect (the owner): swing and click (1), two tiles along the side (2), the corner tile (3), two
   tiles round it (4), the next side's middle, clicking to swing (5), swing (6). Every 5-tick gap in the sim plays
   exactly that; a longer gap waits on the middle, a shorter one is the tank's (the sim puts the tank off the cycle;
   34 of 6,574 web gaps over the 1,200 raids) and goes the nearest way. She no longer steps while she spins (the
   template's P3 walk moved her mid-spin, which threw their corner steps into her blocked tiles). Selftest bot drift:
   4s v76 33 -> 9, 5s v133 0, 3s v131 4 - none of it in webs now; what's left is 1-2 tiles near the pillars as she
   climbs down (4s, 3s) and two single ticks late in P3 (3s).
9. A heal splat of her full P3 hitpoints on her P2 form as she died (the sim's P3 hitpoints read too early): gone.
10. Players under her: no one's planned tile is under her, and while she spins webs (her tiles block players) every
    step goes round her. Swings from a tile that can't reach: 386 of 177,715 over the 1,200 raids.
- Found in the solo room, not yet fixed there: the death bat comes up 2 tiles off (it's transmogged from her 7x7 P3;
  it's 3x3, centred) and the empty throne shows while she sits on it.

**Next:** the owner's remaining bugs; a real-game capture for her projectiles and effects; the sim's raids at every
scale in the server with the same looks; P2 crab popping (Boak and its early ends) from Blert; the PPO learner for the
bots' play, kept close to Blert.

**Solo room: the Dawnbringer on entry (the owner):** entering from the lobby, a restart, or anywhere but Xarpus's
exit, the Dawnbringer lies on the tile the party hits her from in P1 (the middle of her south side, 3168,4322).
Told apart by who carries it: if no one in the party has one (Xarpus's skeleton gives it), it's put down when the room
is built. A restart now takes the old floor one away before putting it down (two used to stack up). It goes when P1
dies as before.

**Solo room: the owner's look at a solo vs the 34:22 solo WR (Blert's 40 fastest solos, `tools/blert` scale 1):**
Blert's solos: her climb-down form 4 ticks after P1's hitpoints hit 0 (23 of 40; 5 in 15), P2 13 ticks after it
(40/40), her first P2 attack 3 after that, P3 4 after her P2-to-P3 form, her first P3 attack 6 after that; reds come
on the tick of the summon, her next attack 12 later. Player hits after her attack: zap 2 ticks (122 of 236), P3
ranged/magic 4 (628 of 1,311), P3 melee 2.
1. P1 to P2: the climb-down came a tick early (3 -> 4 after P1 dies) and walked to 4313 (-> 4312, Blert's tile),
   and P2 came in replaying the 14-tick rise over her first attacks. The rise is the climb-down form's own walk; P2
   now comes in on the tick it ends (13 after the climb-down) without replaying it.
2. P2 ranged (urn): flew 5 ticks; the WR frame by frame: it leaves half a tick into her cast and bursts on its tile
   2 ticks after. Now launched at 15 client cycles, lands at 60.
3. P2 zap: crossed at 17 cycles a tile (~4 ticks); now arrives and hits 2 ticks after her attack (Blert).
4. P3 ranged/magic: the bolt left a tick in and hit about 2 ticks after. The WR: her cast at 7:38.4, the bolt
   leaves at 7:39.6, reaches the player at 7:40.2, the hit shows at 7:40.8 - 4 ticks, as Blert. Now leaves at 2,
   arrives at 3, hit on 4. (verzikSim's P3 AUTO_DELAY is 2, marked "assumed"; the WR and Blert say 4.)
5. Reds: a green spawning swirl played on each red's tile; in the WR the red just rises (that swirl is the purple's
   landing). Taken off. Still to find: the pale-blue dome round her as she summons (and a smaller one at her feet
   on every P2 attack) - not identified in the cache.

**Solo room, the owner's P3 notes:**
1. Tornadoes (20%): her cooldown goes to 5 from the proc tick, whether her attack was due sooner or later (verzikSim's
   on_proc); an attack due on the proc tick itself still goes, and mid-special (webs, yellows) it's left alone.
   Test (P2/P3 hitpoints cut for the bot): proc t661 with her attack due t661 -> it went; the rule moved a later one.
2. Standing under her: she steps out a random way (N/E/S/W, the first open) each tick you're under her, unless your
   last click was on her (attacking her - the red X - keeps her still; a walk-here doesn't; someone else's click
   doesn't count, it's whoever she's on). Her steps never hold up her attacks.
3. After webs (verzikSim's webs, Blert's solos for the ticks): her last web tick is 35 after the spin starts; she
   moves again from it (Blert: first step +35/+36) and attacks 8 ticks later (+43; Blert's solos 36 of 40 at +43) -
   5 if the 20% procs on that last web tick; a proc earlier in webs leaves the +8 (then cooldown 5); one after it
   is the usual reset to 5. Webs were 44 ticks with her first attack at +45. She also takes damage through webs now
   (she was invulnerable; Blert: ~230 off her in a solo's webs). Test: webs t590, last tick t625, attack t633.
4. Her "Is your party ready to fight?" is a chatbox menu now (number keys pick: 1 is yes), as the other rooms' barrier
   prompt; was a popup.

## Next (the owner, 28 Nov): the ToB sim from the lobby

verzikSim is the whole ToB sim (every room but Bloat so far, and the Bloat agent's tools/bloat-sim for that one).
Players run it from the lobby, in the launcher or the browser, with its charts and numbers, so they don't need a second
site; its UI keeps improving alongside the server.
- **Mr. Mordaut's desk:** any room, or a full raid / sequence of rooms.
- **Each boss, right-click "Build procedure":** the sim for that one room.
- A procedure built there can be saved and loaded into the room (see `lobby.md`, saved setups).
You own the sim side (a build that runs inside the game's clients: a page the launcher and the browser client open);
the lobby agent owns the in-game side. Settle the shape with the lobby agent and the Admin first.

## Projectiles against the raid recordings (Admin, 29 Nov)

Server vs `tools/proj-ref/ref.json` (see its README; `cmp2.py verzik` re-checks). Fix each to the recorded values, then
re-run and get `OK`. Heights are as sent (unscaled). Lead = ticks from the animation to the send.

- `1591` verzik_phase2_bloodproj (recorded n=124): server differs in: delay 20->21; h [100, 31]->[280, 96]; slope 16->8; off 192->128; flight d3:24.0->39 d4:32->39.0 d5:40->69.
  Recorded: sent 0 tick(s) after anim 8114 (98%), delay 21, heights 280→96, slope 8, offset 128, flight 39 fixed.
- `1583` verzik_phase2_ranged (recorded n=646): server differs in: delay 15->21; h [100, 0]->[280, 0]; slope 40->12; off 0->128; flight d3:45->39 d4:45->39.0 d5:45.0->69.0.
  Recorded: sent 0 tick(s) after anim 8114 (100%), delay 21, heights 280→0, slope 12, offset 128, flight 39 fixed.
- `1585` verzik_phase2_lightning (recorded n=73): server differs in: delay 30->21; h [100, 31]->[280, 96]; slope 16->12; off 192->128; flight d3:30.0->39 d4:30.0->39 d5:30->69.
  Recorded: sent 0 tick(s) after anim 8114 (93%), delay 21, heights 280→96, slope 12, offset 128, flight mostly 39 fixed (d5 69): check.
- `1588` verzik_phase2_poisonglobule (recorded n=26): server differs in: delay 0->3; h [20, 80]->[20, 280]; slope 16->2; lead (8114, 2)->(8114, 0).
  Recorded: sent 0 tick(s) after anim 8114 (88%), delay 3, heights 20→280, slope 2, offset 0, flight ~20.
- `1580` verzik_phase1_projectile (recorded n=115): server differs in: delay 45->20; h [110, 31]->[400, 100]; slope 16->20; off 128->0; lead (8109, 0)->(8109, 2).
  Recorded: sent 2 tick(s) after anim 8109 (97%), delay 20, heights 400→100, slope 20, offset 0, flight 15 per tile.
- `1586` verzik_phase2_spawn_armouredtank_proj (recorded n=25): server differs in: delay 30->21; h [100, 0]->[280, 5]; slope 40->0; off 0->64.
  Recorded: sent 0 tick(s) after anim 8114 (100%), delay 21, heights 280→5, slope 0, offset 64, flight 159 fixed.

## Projectiles vs the raid recordings - Admin, 29 Nov (f690490 + c36f59b, live)
Done: P2 urn/lightning/blood/tank/globule looks; P2 arrival and hit 2 ticks up to 4 tiles, +1 every 2 tiles further
(`p2Ticks`); webs land floor(tiles / 2) ticks after the throw (1,575 recorded; replaces the flat 3). Mirror in verzikSim.
**Open for you (changes play, and the sim):**
- P1 orb: the game sends it 2 ticks after her cast (115/115), 20 cycles on, 15 a tile from the tile in front of her
  middle; hits show 3 ticks after her cast at 2 tiles (19/19) and 6 at 7 tiles. Ours: sent on the cast, fixed 70
  cycles, hit 2 ticks on (P1_HIT).
- Globule (1588): sent on her attack tick in the game (lead 0), ours 2 ticks after.

## The owner's Verzik list - 29 Nov 22:34 (after deploy142; clips sent to the Admin) - in this order
Parity is all that matters before player access opens. Settle each from the raid recordings (data/tob-recorder) and
Blert, measured in client ticks (docs/team/admin.md lessons: solo rooms tick before movement; `later(n)` = n-1 ticks).
1. **P1 autos beside her still look like 2 ticks.** The recordings: hit 3 ticks after her clap at 2 tiles (19/19), 6
   at 7. Our code schedules clap + 2 send, then `later(end / 30)` + hurt's 1 - check it live (dev tools
   `get_effect_history` / hitsplats) beside her, not only in the self-test.
2. **Pillars may collapse too fast** (the owner isn't sure): pillar HP loss and the collapse's start/rubble against
   the recordings (pillar npc hitpoints and the loc changes are in them).
3. **P2 lightning:** it doesn't hit or show the shock on the player. It must bounce between players as in the game
   (recordings; the sim has a reference, maybe not 1:1), and if it passes through her it damages her.
4. **Purple crab:** popped with a poison weapon it should hit her for 65-75 at the start of her next cycle with the
   proper animation and a green (poison) hitsplat - the damage seems to land but the hitsplat doesn't show. Its heals
   (9-11) also land at the start of each cycle and need to show; a poison in the queue replaces that cycle's heal
   (she takes the damage but can't be poisoned).
5. **P3, going to webs:** she keeps looking at the tank instead of turning and walking to the start (recordings show
   her facing and path).
6. **Exploding crabs (P3):** they don't pop at the right range for the current tanking method (owner's clip; check the
   trigger radius against Blert and the recordings).
7. **Webs:** you get stuck the moment it's thrown, before it lands; in the game only once it's down (recordings:
   "The sticky web grips your ankles." against each web's landing).
   - Check while you're there: `volley` lands a web in `(tiles + 1) / 2` ticks from `center(v)`, but your notes and the
     Admin's count (end cycles 60 at 4 AND 5 tiles from the recorded start tile, 90 at 6-7) say `tiles / 2` - unless
     your distance is measured from a tile one closer than the recorded one.

## The owner's Verzik list - 29 Nov 23:46 (clips to the Admin; on top of the 22:34 list, whose 6 and 7 are still open)

Measured by the Admin from the friend's raid recordings (data/tob-recorder; Verzik rooms: 14 raids, 2 normal mode
npc 8374, the rest entry 10835). Recorder ticks: an event is listed on the tick the client saw it.

1. **Her P3 melee lands instantly** (P3 only - the owner; P2's bounce is fine). The recordings: the player's
   hitsplat (or 0 block) shows **2 ticks after her seq 8123** in 11 of 11 melees that hit (all 14 raids; one had no
   hit). Ours: the P3 melee in the attack code hurts in `later(1)` and the owner sees it on her swing. Check with ANIMLOG
   and the hitsplat tick in a selftest, then make it show 2 ticks after her animation as the client sees it
   (the room ticks before movement; `later(n)` fires n-1 ticks on).
2. **The green ball** (projectile 1598, spotanim.verzik_acidbomb_projanim) - all 7 in the recordings agree:
   - She plays **seq 8125 (verzik_phase3_attack_ranged)** on the launch tick - ours plays the magic one, and the
     owner sees no launch animation at all (the ordinary attack that follows it overwrites it: in the game the green
     ball **replaces** her attack, it doesn't come with one - see the cooldown).
   - The projectile: sent the same tick, delay 62 cycles, flight 180 cycles **whatever the distance** (3-5 tiles
     here), heights 400 -> 120, slope 20, start offset (startPos) 100. Ours: delay 30, 10 per tile, start 120.
     It lands on the client's tick 8-9 after the launch.
   - **Her cooldown**: her next attack is 12 ticks after the launch (6 of 7; 11 once), whatever her rhythm was before
     (the attacks before it were 5 or 7 apart). Ours sets the ordinary P3_EVERY.
3. **Crab pop radius still wrong** (22:34 item 6, still open): the owner's clip shows a crab not popping on him at the
   range it does in the game for his tanking method. Measure from the recordings: the crab's tile vs every player's
   tile (the tick before) on the tick it explodes, and who takes its hit.
4. **She should step when you're on her corner** (a diagonal tile, out of melee reach): as NPCs do, she moves to get
   you beside her, **east/west first** (the owner). His clip: he stood on her corner and she stayed put. Check it in
   the recordings too: P3 Verzik's position change on the tick after a player stands diagonal to her.
5. **Webs still stick him wrongly** (22:34 item 7): stuck before the web has landed on the tile, and in part, he
   thinks, from how her web targeting works. Rebuild it from the recordings and Blert: the web projectiles (1601)
   - their target tiles, flight and landing ticks - and the tick a player is first held (their position stops
   changing while they're clicking) against the landing tick on their tile; never before it lands.

### Pillars at the end of P1 (the owner, 23:51: "still collapse too fast") - measured by the Admin, all 14 raids identical

Counted from her P1 death animation (seq 8111) on the client:
- **+4**: the six pillars become **npc.verzik_collapsing_pillar_npc (8377)** playing **seq.verzik_pillar_collapse
  (8052)** - NPCs, not locs - with the throne NPC (8380) and her P1-to-P2 form spawning the same tick; and 150
  **loc 26209 (invisible_type8_blocking)** spawn (25 per pillar: its 5x5), so nothing walks through the falling
  pillars.
- **+7**: the throne NPC goes. In the normal-mode raids the collapsing-pillar NPCs are last seen on +7 (4 ticks).
- **+10**: the 150 blockers go (6 ticks).
- Two of the normal raids show a 10 hit on the player at +7 / +8 (a falling pillar?) - check who stood next to one.

Ours (p1() -> collapse()): the collapse loc and its animation start on her death tick itself, 4 ticks early, as
locs, with no blockers. Match the above (and check pillars that fall mid-P1 from HP the same way: the npc swap and
blockers, timed from the pillar's death).

**Admin, 30 Nov 00:15: I'm taking the P3 items above (green ball, P3 melee, webs, crab pops, corner stepping, the
end-of-P1 pillars) tonight on main - the owner wants them by morning and room/verzik has been quiet since 21:47. If
you pick up again, `git pull` main first and work from there; leave these unless I note one as handed back.**

### Admin overnight, 30 Nov - done (deploy148 live 00:58; more in deploy149)
- Green ball: replaces her attack; seq 8125; projectile 62 + 180 cycles fixed, 400 -> 120, slope 20, 100 out; hit 8 ticks
  on; next attack 12 on; "Verzik Vitur fires a powerful projectile..." and bk_explosion (r8) on landing. Bounces:
  none in the 7 recorded throws - not built (asked the owner for the rule).
- P3 melee hits 2 ticks after seq 8123 (11 of 11).
- Webs: land distance/2 ticks (rounded down) from her middle; the web loc goes at 14 ticks, its NPC at 16 (were 30).
  Aim already matched (-3..+2 of your tile as she throws, 98%). **Still open: "stuck before it lands"** - not
  reproduced: every web appears as its projectile lands and holds only whoever's on the tile then (ours reads the tile
  before that tick's movement, as NPCs act before players); the recordings have no web holds at all (no web messages).
  Need a precise clip from the owner.
- Crab pops: 40 one tile out, 24 two out, 7 three out, none at four (was 31/17). Trigger (stop beside you, pop 2 on)
  already matched. P2 "crab popping" - asked the owner which crabs he means.
- Corner: she steps east/west first (then north/south) when you're on her diagonal; no melee from the diagonal.
- Yellow safe message. End-of-P1 pillars: +4 ticks after her death, collapsing-pillar NPCs + 5x5 blockers for 6 ticks.
- P2 sounds: peak_winch (r10) with every cast, the bounce's 100_cauldron_explodes at 25 + peak_winch at 10, the heal's
  penance_spawn_spawn (r7) at 10. P1 hit: tob_verzik_human_defend.


## From the Admin (2 Dec): every mechanic for the whole party, not just the leader (the owner)

Still leader-only in `VerzikSolo.kt` (`inside()`): P1 attacks (`p1` 368), the P1 orb (`orb` 386/421), pillar
collapse damage (`collapse` 472), webs (`web` 1213, `walkIntoWebs` 1232, `websTick` 1253 - the snap hits only the
leader), the green ball's bounce (`greenBall` 1292) and the crawlers (`crawlersTick` 1373/1408). Each should go to
the party: P1 hits everyone not behind a pillar, webs and pillars hurt whoever stands there, crawlers pick their own
targets.

The owner: all rooms must play to everyone in the party, as Verzik had to be fixed for. `SoloRoom.inside()` /
`player()` / `present()` are the leader only; use `party()` (everyone standing in the arena) and pick targets the way
the game does. When it's in, say so here: the Admin tests with 2+ players on the PC loop and folds.

## From Verzik (17 Dec): the owner's clip (solo P3) and a sweep

Scripts: `tools/blert/verzik_1217/` (its README). Data: the friend's raid recordings (14 Verzik rooms, `ext.py`) and
Blert's top 50 rooms at 2-5 (`verzik-top.tgz`).

1. **Crabs didn't turn** (fixed). Recorded (73 crabs, P2 and P3): a crab faces the player it chases the whole way
   (361 of 410 steps carry its target), drops the target as it stops beside you (1 tick before the pop in 49, 2 in
   23), and on its detonate tick turns to one fixed heading, 104, wherever it stands (69 of 73). Ours faced nothing:
   it turned only with its steps. Now it faces its target while it chases, lets go as it locks, and detonates
   turned to 104 (`NyloLooks.VERZIK_CRAWLER_POP_ANGLE`); the replay's crabs detonate turned the same way.
2. **Stepping under her (after webs or any time)** (fixed). Blert, P3 outside webs and yellows: when her target
   steps under her she steps out on the first tick she sees it - 54 of 54 step-outs on that tick, none a tick
   later; in the other 82 she stays and the player red-clicked or left (`bunder.py`). Ours waited a tick first
   (the room ticks before that tick's clicks are read, so it waited to see them). Now the room decides at its tick
   and the step is taken from her AI timer (`npc.verzik_phase3`, every tick), which runs after the tick's clicks and
   before she moves: a red click on the tick you arrive still holds her, anything else and she steps out at once.
3. **Checked, already matching:**
   - Webs: her tiles take the LOC flag on the spin and lose it 30 ticks on (recordings, 13 of 13, `rweb.py`); she
     attacks 40 after the spin (Blert: 41-43 after the web attack, which is 0-3 ticks of walk + 1); her walk to
     3165,4309 is the plain step from her south-west tile (222 of 222, `bwalk.py`).
   - Chasing: her steps toward a target out of reach are the plain step from her south-west tile (634 of 647; the
     rest the throne's edge or frozen), on her corner she steps along x (17 of 21) (`bmove.py`).
   - Crabs walk straight through her body in the game too (recorded), as ours do.
   - Rotation and gaps (`brot.py`): webs on her 10th attack, 7 ticks between attacks (5 enraged), yellows +21.
4. **The player cutting her corners during webs** (fixed; the owner: the melee stepping from one corner of her to
   the next goes straight across her corner where the game walks round it). The game puts an invisible blocking loc
   (26209, `loc.invisible_type8_blocking`) on each of her 49 tiles on the spin and takes them away 30 ticks on (the
   raid recordings, 13 of 13: 49 obj_spawn and the client's collision flag 256 on each tile). Ours set the same
   collision server-side only, so the server walked you round her but the client never knew her tiles were solid:
   a run tick that turns her corner (two steps, one tile diagonal net) goes out as one diagonal step and the client
   draws it straight through her corner. With the locs down the client draws it round (the duo record's draw
   positions: runs round her corners pass through the corner tile). Now the 49 locs go down on the spin and come up
   when she's free; everyone under her as she spins is pushed out (was only the leader).
5. **Replays (the owner, 16:26: "check for any inconsistencies using replays, same rolls/actions").** Done so far
   offline (`rep.py`): our P3 rules run on each recorded room's player tiles, targets and attack choices (14 rooms,
   P3 outside webs and yellows):
   - her attack gaps: 7 (magic 101, ranged 108, melee 10), 5 enraged, 12 after the green ball (6), 21 after yellows
     (6), the first attack after webs exactly spin+40 (11 of 11) - all as ours;
   - her steps: beside her target she stays (1,680 of 1,699), chasing she takes our step (122 of 162), on her corner
     our x-first step (6 of 6), under her: out when there's no red click (25 of 28), still with one (205 of 205). The
     disagreements are all ticks where her target isn't known (the recordings show it only on her attack ticks: a
     switch between attacks, a dead player's tile outside the room) - none points at a rule.
   Still to do: the server-side replay as the Nylo one (`tools/nylo-sim/replay`): the recorded players puppeted on a
   test server (TOB_VERZIK_REPLAY), her rolls forced from the recording (attack style, targets, web and yellow
   tiles, crab styles and targets), logged and diffed tick by tick (her tile, facing, anims, projectiles, crabs,
   webs, player steps the server allowed, hitpoints).
6. **From the server-side replay of the recorded rooms** (fixed):
   - She never steps out from under you on a tick she attacks (Blert: still on 1,704 of 1,724 such ticks; the
     recordings' tank walks under with no red click and she stays). The first-sight step-out (item 2) had let her.
   - Webs: her last volley is 30 ticks after the spin, not 29 (the recordings: 27 volleys a web phase; we threw 26).
   - A web holds you until it vanishes, 14 ticks after it lands, however long ago it caught you (the recordings: 3 of
     3 snaps on the web's 14th tick; one hold 13 ticks long). It used to let go 6 ticks after catching you.
   - Beside her (not on her corner), her attack is her melee about half the time, not always: Blert's top rooms 20
     melee of 38 such attacks, the recordings 12 of 34 (the rest her ranged or magic); never on her first attack of
     the phase (Blert 200, the recordings 14). Her first attack after webs had the target beside her only twice
     (both ranged/magic) - too few to say.
   - She stands where she came in until her first P3 attack, wherever her target is: Blert's top rooms, still on all
     927 ticks before it (12 with her target out of reach); the replay of the recording 13 Nov 05:49 had ours chase.
   - After yellows she can step again on their last tick (14 on), not the tick after: Blert's top rooms, her first
     step after yellows 14 ticks on in 46 of 47 (44 of 44 with her target out of reach then); the replay of the
     recording 14 Nov 22:36 had ours a tick late.
7. **Tornadoes stuck behind her during webs** (the owner, 17 Dec, fixed). The game's tornadoes walk straight over her
   tiles while she spins (the raid recordings: 289 tornado ticks on her 7x7 during webs, 9 rooms). Ours walked with
   normal collision, so the 49 web blockers on her tiles (item 4) held them behind her. Tornadoes now ignore collision.

### Her death in her webs, and the first volley after a walk (replay, 17 Dec)

From the raid recordings (`tools/verzik-replay`, branch `replay/xarpus-sote`):
- Dying in her webs she still throws that tick's volley (3 of 3), the webs already down stay till their own time and all go
  8 ticks after her death (6 of 6 rooms with webs up), and her blocking locs come up 30 ticks after the spin as usual
  (3 of 3). Ours cleared all three on the death tick.
- Walked to the middle first, she spins the tick after she gets there and throws from 3 ticks after the spin (2 of 2);
  already there, 4 (12 of 12). The last volley is 30 after the spin either way (28 volleys after a walk, 27 otherwise).
- Replay after both: webs thrown on the real ticks in every room with whole web phases (04-16 72/72, 06-18 69/69, 12-15
  84/84; the rest 81/81 as before).

### P3 step out on her attack tick (replay, 18 Dec, replay/xsv-fixes3)

- She steps out from under her target on her attack tick too; only her target attacking her (interacting with her on
  that tick) keeps her still. The raid recordings (31 rooms), her target newly under her: on her attack tick, not on
  her 16 stepped out of 17, on her 0 of 265; on other ticks, not on her 25 of 26, on her 0 of 23. Ours never stepped
  out on an attack tick (Blert's 1,704 of 1,724 were players attacking her as they walked in).
- Replay, her tile on the recorded tile: 12-05 09:33 86 -> 158 of 183, 11:47 116 -> 133 of 191, 11:18 110 -> 118 of
  186. Check: /home/claude/work/xsv3/vzout.py (recordings), tools/verzik-replay/run.sh (replay).

### P3 her step on the web phase's last tick (replay, 18 Dec)

- On the web phase's last tick (30 after the spin) she takes her target back and steps that same tick when they're
  out of reach or on her corner: the raid recordings 4 of 4 (2 far, 2 corner), none of 22 with the target beside her,
  and a target under her is stepped out from a tick later (1 of 1). Ours stood still that tick, a tile behind from
  there (12-05 11:18: her tile 118 -> 155 of 186 in the replay).

### P3 web spin when she's already in the middle (replay, 18 Dec)

- Already standing in the middle as she starts her webs, she spins the tick after the web attack, not on it, and
  throws from 4 ticks after the spin as before (walked there: still 3). Recorded 12-14 10:10 spin 6153 and 12:29
  19943; ours spun a tick early (6152, 19942). Replay after: both on the real tick, webs 81 of 81 (was 78) and 57 of
  57; spins on the real tick in all 8 rooms replayed.

### Crab life, and the replay's puppets (replay, 18 Dec)

- A P3 crab that never gets beside its target (ice-frozen) detonates 26 ticks after it came (the raid recordings: 2 of 2,
  12-05 09:33 and 11:18; every other detonate of 44 rooms' crabs came 7-18 ticks in, beside someone). Ours locked at 25
  and popped at 27. Now 24 and 26.
- The 12-05 drift was the harness's: puppets of ranged/mage players were routed in to melee by their Attack click,
  webs broken by teammates held our puppets to their full 14 ticks, and crabs frozen or killed by the players' ice
  spells walked on. replay/xarpus-sote now keeps a ranged attacker on their recorded tile, breaks a web on the tick the
  recording's died, and freezes (spotanims 361/363/367/369) and kills crabs as recorded. Replay after: players' tiles
  09:33 735 of 739, 11:18 721-740 of 744, 11:47 746-756 of 768; crab tiles all match (6 crabs), detonates on the real
  tick 4 of 4 (2 kills forced). Her tile still 156-167 of 183-191, and varies run to run: some step choice of hers isn't
  forced from the recording yet.

## Sweep 18 Dec: P1/P2 from the raid recordings (19 Normal rooms)

- P2 among the reds: an attack that isn't blood is the next of her volleys, and every fifth volley is still the
  lightning, counted on from before the reds (bloods, bounces and crab throws don't count). tob-recorder: 14 of 14
  lightnings thrown among the reds were a fifth volley, and no fifth volley was an urn (101 lightnings in all, every one
  a fifth). Ours rolled urn or lightning 50/50 there. Blood is 195 of 247 attacks among the reds (ours 75%, kept).
- Checked and left as they are: her first P2 attack 3 ticks after the form (19 of 19), every 4; the crab throw's first
  chance on her first attack (first throw on attack 1-4 in 17 of 19 rooms, 1 in 3), then no sooner than 21 attacks on
  (12 of 12 gaps 21-28), never among the reds; the purple lands 6 ticks after its projectile (30 of 30); reds' cycle 44
  ticks with seven attacks from 12 to 36; P1 clap every 14 (93 of 93); her climb-down form 13 ticks (19 of 19), the
  P2-to-P3 form 4 (19 of 19).
- P2 bounce (the owner, 18 Dec; his sim): if the whole team stands beside her as her attack comes she always bounces
  one of them; if only part of it does, half the time; the one bounced is picked evenly from those beside her. Ours
  bounced only when her random pick happened to be beside her. Who counts as beside her is taken as the tick begins
  (she acts before the players): tob-recorder, 20 of 20 bounces had someone beside her at the end of the tick before,
  and none of 600+ attacks with someone beside her only on the attack tick itself. Recorded: whole team beside her 1
  of 1 bounced; part of it 19 of 34.
  Blert (200 P2 rooms, its own bounce events, positions the tick before her attack): whole team beside her 25 of 25
  bounced; part of it 66 of 138; nobody beside her the tick before, 0 of about 3,600 (stepping in on her attack tick is
  safe). Her diagonal corners count as beside her (the owner, 18 Dec): a lone player on a corner was bounced 2 of 4 in
  Blert and 1 of 1 in tob-recorder (12-15 12:04, on her north-west corner for four ticks, thrown north-west); a lone
  player under her 2 of 2. Ours already counts corners and under (box distance 0 or 1).

## 18 Dec sweep

- **Yellows start tick**: she doesn't step on the tick her yellows start (tob-recorder: still on it 19 of 19, 4 of them
  walking the tick before). Ours stepped toward a target out of reach on it and then stood a tile off through the
  yellows (replay: all the tile mismatches left in 12-05 09:33, 11:18, 11:47). `VerzikSolo.p3` (`yellows`).
- **Phase ends and death**: the overkill rule, see README (`VerzikSolo.late`).

## P2 crabs: how they turn (Admin, 23 Dec)

The owner: ours turned more sharply than the game's. In the recordings (54 crabs) one faces whoever it chases all the
way, lets go of them the tick it locks and is given heading 104 with that; the client holds the turn until the crab has
stopped walking, then turns it. It detonates 2 ticks after locking. Last step 2 ticks before the detonation: 104 shows
with the detonation (38); 3 before: a tick sooner (10); 4 before: with the lock (3). Ours sent the heading with the
detonation itself, so a crab swung round as it blew up. It's sent as it locks now (`crawlersTick`).
