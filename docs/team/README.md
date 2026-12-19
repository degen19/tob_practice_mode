# ToB practice mode — the agent team

Read this first, then your room's brief in this folder. Every agent works from this page, and the Admin keeps it current.

## The goal

A Theatre of Blood practice server that plays like OSRS, 1:1. The owner, or a team, raids with bots filling the empty
seats. The bots play like the fastest real teams in Blert, role by role: same gear, same ticks, same specs, same
positions. A bot behaving in a way no real team would is a bug, even when it's fast.

Ground truth, in this order:
1. **The owner's word.** It overrides everything below.
2. **Blert:** recordings of real raids (`tools/blert`).
3. **The owner's recordings,** and the existing sims (verzikSim.JS, `tools/nylo-sim`).

**Raid recordings (29 Nov, a friend of the owner's):** branch `data/tob-recorder` (read its README). 303 whole raids from
a recorder plugin: every tick's NPC and player tiles, projectiles, animations, spot anims, sounds and his own clicks,
with client cycles. **Mainly for checking mechanics** (NPC pathing and movement, projectiles, attack timings). He labs
a lot in game, so a raid informs bot play only where it looks like real raiding and agrees with Blert; drop the
experiments. Never merge it into main (it holds other players' names and chat).

## Repos

- `degen19/tob_practice_mode`: the server (OpenRune, Kotlin). ToB lives in `content/raids/tob-bloat`.
- `degen19/verzikSim.JS`: the browser and Node Monte Carlo sim for Verzik, Sotetseg, Xarpus and Maiden. Several
  server rooms are ports of its engines (see "Tie-ins").

## How we work: branches, one Admin

- Each room has its own agent and branch, named `room/<room>` (for example `room/maiden`; the lobby is `room/lobby`), in `tob_practice_mode`. If
  you change verzikSim.JS, use a branch of the same name there.
- **You never deploy.** Only the Admin puts anything on the owner's PC: no `.data/restart.flag`, no copying files to
  the PC. Two agents restarting the server collide, and the owner may be in it watching.
- Push only tested changes. Each commit message says what changed and what it did, with numbers: the room's time or
  tick, failures (leaks, stalls, deaths), and before vs after from the same test.
- Stay in your room's files. Shared files (`SoloRaidScript.kt`, `SoloRoom.kt`, `NyloLoadout.kt`, `RaidBots.kt`,
  `BotCrew.kt`, the pack's `tob_npcs.toml`) are allowed, but say so in the commit message so the Admin can watch for
  conflicts. Pull main often: `git fetch origin && git rebase origin/main`.
- The Admin merges `room/*` into main after a combined test, deploys to the PC, and gives the owner a short summary per
  branch.

## Standing rules (from the owner)

- Builds only ever get better. Never ship something slower or less correct than what's live.
- Keep whatever process is better. Don't leave old and new paths side by side behind switches.
- Make only the change asked for. No drive-by edits.
- **Nobody ever loses a tick.** Real teams don't. Fix the cause. Any catch-up logic is only a safety net.
- Never type the owner's password anywhere, and never repeat it.
- No changelog or patch notes until the owner asks.
- `AGENTS.md` at the repo root is the code style. Highlights:
  - gamevals spelled out in full;
  - minimal comments;
  - `SCREAMING_SNAKE` constants;
  - lookup data in the cache;
  - varbits over attrs.
- Commit messages end with:
  ```
  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  Claude-Session: <your own session link>
  ```

## Testing without the owner

**First-time setup:**

1. `git pull`. `api/generated/build.gradle.kts` is now in git; before that, the build stopped at `api/inv-plugin`.
2. `cp game.example.yml game.yml`, if `game.yml` isn't there.
3. `./gradlew install`. It downloads the OSRS cache from OpenRS2 into `.data/cache` and builds the server cache.
4. `./gradlew -q :or-cache:buildCache`. It generates `api/generated`'s sources (dbtable and enum accessors).
5. `service postgresql start` (or the embedded one install sets up), then `./gradlew -q :server:app:classes`.

If OpenRS2 is unreachable from your workspace, tell the owner. The Admin has a working cache and can hand it over.

- **Build:** `./gradlew install` once, then `./gradlew -q :server:app:classes`.
  - If you touched a `-pack` module, a `gamevals.toml` or CS2, also run `./gradlew -q :or-cache:buildCache`.
  - PostgreSQL has to be running: `service postgresql start`.
- **Bot batches** (Maiden and Nylo have bot crews): `tools/bot-batch`.
  - It runs n bot teams in one server at 60 ms ticks and prints one result line per team.
  - Set `TOB_TRIO_TRACE=1` for per-tick bot traces.
  - Batches are noisy: 12 rooms run together and the machine lags. Compare builds on at least 24 rooms, and on the same
    machine.
- **Room self-tests** (bots play the sim's plan live, no client needed):
  - `MAIDEN_SELFTEST`, `BLOAT_SELFTEST`, `NYLO_SELFTEST`, `SOTE_SELFTEST`, `XARPUS_SELFTEST`;
  - `TOB_SELFTEST=maiden,bloat,...` walks a solo bot room by room.
  - See the `V*Script.kt` files in `content/raids/tob-bloat/.../bloat/`.
- **Other useful environment variables:**
  - `TOB_HIT_TRACE`, `TOB_NYLO_POLICY` (a Nylo weights file);
  - `TOB_TRIO_ROOM=maiden|nylo`, `TOB_TRIO_SIZE=4`, `TOB_TRIO_PARAMS`.
- **Blert data:** `tools/blert/README.md`. It covers the bundled top-trio Maiden and Nylo rooms, and how to fetch any
  room's events from the Blert API.
- The owner watches in a real client. If something needs eyes, ask the Admin to deploy it.

## Tie-ins to verzikSim.JS

- **Sotetseg, Xarpus and Verzik:** the server's `bloat/sote/SoteEngine.kt`, `bloat/xarpus/*` and `bloat/verzik/*` are
  ports of verzikSim's engines, so the same seed gives the same raid.
- **Verzik plans:** `src/main/resources/verzik/verzik5.json.gz` holds them, exported by `solve5.mjs` / `vexport.mjs`.
- **Change both sides together.** A mechanic fixed on the server gets fixed in verzikSim too, and the other way round.
  The Admin checks that the two still match.
- **verzikSim's own rules** (its `HANDOFF.md`, `CONVENTIONS.md`):
  - nothing goes live on GitHub Pages without the owner saying "push";
  - the `.xlsx` template is edited only by patching its XML.

## The shared to-do list

- **Shipped 1 Dec (UK 19:51Z):** Maiden's tomato stat drain off, lobby npcs stand still, Return to lobby with a ranged or
  magic weapon on, no room books, party board applicants. Launcher 1.0.3: RuneLite's script overlays always apply
  (Spellbook reordering, Key Remapping). Still open: Mr. Mordaut's double Switch mode; the party window updating
  live; Queued: Nylo split timing to Blert's (kill -> split 7, timed-out big splits at 55; e1 commit on main), for
  Nyloer's split labels.
- **Barriers and the "ready to fight?" prompt, every room (the owner, 29 Nov; the lobby agent, who owns
  `SoloRaidScript.kt` / `SoloBarrier`, with each room agent for their crew's entry tick).** References in
  `docs/team/refs/` (real game): `real_bloat_entry.mp4`, `real_verzik_entry.mp4`, `real_ready_prompt.png`,
  `real_ready_please_wait.png`, `real_verzik_talk.png`.
  - Entering a barrier must look and time the same whatever tile you enter from, as in `real_bloat_entry.mp4`,
    including how soon you can act or queue an action after passing. The owner still sees early actions on some
    barriers after e9238f4.
  - The prompt is "Is your party ready to fight?" with "Yes, let's begin." / "No, don't start yet." in every room
    (Verzik's solo room and the `::bloat` room say "Yes, let's go."). After Yes, the first line turns to
    "Please wait..." for about one tick, and the party goes through on the next (`real_verzik_entry.mp4` 3.2-3.8 s);
    ours goes through on the click's own tick.
  - Verzik: Talk-to first shows her chathead, "Verzik Vitur": "Back again for more? I admire your perseverance.
    Shall we begin?" (`real_verzik_talk.png`); Continue then opens the prompt above (the Verzik agent).
  - **From the raid recordings (Admin, 29 Nov; 14 Verzik starts, every barrier):** the only chatbox interfaces are
    231 (her chathead) and 219 (the options menu). Verzik: 231 "Back again for more?..." -> Continue -> 219 (next
    tick) -> Yes -> 231 "Verzik Vitur: Oh I'm going to enjoy this..." on the next tick, the same tick she transforms
    (npc 8369->8370, 10830->10831 in entry) and the fight starts; that chathead closes itself 0-1 ticks later, no
    Continue. **Done by the Admin (29f92e6):** `chatMenu` now opens 219 (it had put the parchment `menu`, 187, in the
    chatbox), and `VerzikSolo.begin` shows both chatheads.
    Barriers: 219 only (the click on Yes, then "Please wait..."), and the room's varbits 6447-6449 flip on the tick
    it closes. The crossing, from ~1,200 recorded (your own tile each tick): you stand at the barrier when the menu
    opens; after Yes you move 2 tiles through the barrier in one tick, then don't move on the next tick (90% of
    790, even with a walk click already queued); both ticks show pose 819. Then the run goes on at 2 tiles a tick.
    So a click made on the crossing tick takes effect a tick later, never on the crossing tick itself.
  - Any change to the entry tick moves every crew's walk-in (Maiden's `walkIn` on the instance tick, Nylo's waves,
    Xarpus's answer timing): rerun each room's batch.

- **Nylo:** bots to a 2:55.2 median boss spawn in trios (from about 2:57.6 now). Specs are in the sim and in
  `NyloCrew`, but not live yet: the mage's Tome spec (Zorya's flow) once a room on a Lightbearer, the melee's one
  Dinh's, and Death Charge for the ranger and melee. Then the Nylo boss in the sim, with spec limits, and a PPO learner
  kept close to Blert's human play.
- **Maiden:**
  - **Live:** the team's tick (no lost ticks), freezers tbowing from range, the 30s missing-crab handling, preloads on
    clumps.
  - **Open:** finish removing every cause of a lost tick, and the mfrz's tick in 4s.
- **Sounds:** record a real raid with the dev-tools plugin (`get_sound_history`) to fix sound timings. Spec sounds are
  still missing for ZCB, Elder maul, Ralos and Dinh's.
- **The owner's plans (29 Nov, for later - don't start until the owner says):**
  - The correct Entry and Hard modes; Hard mode has its own lobby style.
  - A custom **Hell Mode**:
    - its own lobby style (lots of fire and reds), the NPCs recoloured, and new mechanics and maybe extra phases;
    - an example: at Maiden, stepping in blood spawns a tracking tornado per player (as Verzik's). When it lands it
      takes 50% of their hitpoints, heals Maiden 5x that, and adds +2 to her max hit per tornado (no cap, still
      reduced by protection prayers);
    - no bots and no single-room practice: players jump into the rift (the Inferno animation) and play every room
      in order, 1:1, with no prior knowledge of the added mechanics;
    - maybe a leaderboard for the first to complete it.
- **Later:**
  - spectating from a bot's view;
  - 5-man teams;
  - mage on Lunars with spellbook swap as a config option for the grouping and play-along modes.
- **Release plan (the owner):** grouping with people first; bots later, once they're ready.
- **Live server, no room commands (the owner):** players can't teleport between rooms or watch with `::` commands;
  they watch from the lobby (right-click a boss, Watch, pick a scale, with a warning when no procedure is built). See
  `lobby.md`.
- **Team builder, plans and bot runs (the owner, 12/5-12/6):** the library, seats, gear and trade plans, the supply
  chest, watch mode and how bots carry a plan out. See `team-builder.md`.
- **Practice toggles:** always max hit, infinite supplies and infinite spec apply to people only, never to raid bots
  (`PracticeSettings.*For(player)`, e56ed17). Use those accessors in any new check.
- **How players connect (the owner), two choices on the site:**
  - **Play with Launcher:** an open-source launcher (code linked on the site) that opens the player's own RuneLite
    pointed at this server, with their own plugin settings. Nothing runs on our machines per player.
  - **Play in your browser:** a web client with its own plugins, written for it (as OpenScim does), noted on the site
    as "may not match RuneLite 1:1". Also runs on the player's machine.
  - Browser and launcher players group together: one game server, one protocol and cache for both clients.
  - No streamed RuneLite (it would cost the host per player-hour).
- **Before going live:**
  - delete `.data/dev-any-password.flag` on the owner's PC (Admin);
  - remove scratch trace code.

## Before calling anything a mismatch (replays, recordings, Blert)

The owner, 17 Dec: "If you're not catching that sort of thing without my input, then I'd presume you're not being thorough
enough" (stacked players at Bloat looked like the flies hit too rarely; they were casting Lunar stalls, which hold hits).

1. Check every player-side cause around the ticks in question: spell casts (Lunar stalls, Vengeance, thralls, Death
   Charge, freezes), prayer switches, gear and weapon swaps (last-tick equips included), eating and potions, specs and
   chins, red clicks vs walk clicks, deaths and teleports.
2. Confirm the replay reproduces every one of those recorded actions; if it doesn't, extend the puppet before judging
   the room.
3. Only then call it a server mismatch, and write down which causes were ruled out.

## Lunar stalls and movement (18 Dec, the owner: "can move while stalled")

Spellbook Swap, Humidify and Hunter Kit now hold the path from the cast tick to the stall's end everywhere, whatever is
clicked meanwhile (before: only at Bloat or with a long queue pending, so only a Preserve flick stopped you). Raid
recordings (318 files, `tools/tob-recorder/analysis/stall_movement.py` then `stall_summary.py`): casts made mid-walk
with no step on the cast tick never stepped inside the stall (walk-here 224/224, red-clicked NPC 235/235);
the recorder's own walk clicks during a stall moved nobody inside it 108/117 and the old or new route goes on at the end.
Unchanged, by the data: a red click on something standing still carries on (Maiden, Sotetseg's shark), NPC Contact keeps
the `StallRules` places (33/33 walks went straight through Contacts at Sotetseg's maze), the commorb, gear on a stall's
last tick, held hits.

Spellbook Swap by cast method and destination (18 Dec, the owner: "players don't use the left click menu for casting
sbs ... they MES and left click swap-to-SpecificBook"; `sbs_cast.py`, 371 recordings, 476 Swaps cast mid-walk):
- Cast method is only visible for the recording player. None of the 1,629 own casts had the book-choice dialog open:
  TM 19's 8 are the direct book option (`Arceuus`, op 4), T O O K I E's 1,621 carry no menu click at all. The direct
  option holds a walk-here path (TM 19 2/2; own walk-here casts held 61, a step on the cast tick then held 23, ran on
  4 - 2 of them in Sotetseg's shadow realm). Our server already routes it like NPC Contact's direct option (op 2-4 cast
  at once, op 1 asks); its hold matches the data, so nothing changed. Teammates' cast method can't be seen.
- The ones that never stopped are paths to a loc, not a cast method: walks ending on a Formidable passage (Enter /
  Quick-Enter) ran through 19/20; walks ending on a room Barrier ran through 20/92 (most of the rest are walk-here
  stacks beside it); red clicks on an NPC 2/172 (Maiden, standing still). Walk-here: held 146, cast-tick step then held
  23, other 16, ran through 7. Loc paths (and red clicks on a still target) already carry on in `Player`.
- By place: Bloat held 119, ran 13 (one teammate running the lobby round to the west barrier, 13/13); elsewhere held
  247, ran 33. No Preserve on any own mid-walk cast (held 88, ran 3). Open: Sotetseg's shadow realm, walk-here ran
  through 2/2 (as NPC Contact there) - too few to change.

## Replay findings (18 Dec, branch fixes/replay-findings)

- NPC Contact's cast spotanim is 728 (`quest_lunar_magic_flax_strim`, height 92), not 730: tob-recorder, 41 of 41 casts
  (anim 4413) at Maiden and Sotetseg showed 728; the 24 other 4413 casts (spotanim 733) were teammates' other Lunar
  spells at Bloat.
- Soulreaper axe (ornament), obj 33335: it had none of the base axe's params in `.data/raw-cache/server/items.toml`, so
  its swings fell back to the unarmed punch (422). tob-recorder: swings with the ornament axe show 10172 (300), its
  block 424 (98) and spec 10173 (12), as the base axe (262/62/6). It now carries the base axe's params (attack, walk, idle and block anims, sounds, speed); rebuild the cache.
- A player's two animations on one tick: the later one replaces an earlier one of the same priority (cache forced
  priority). A thrall cast (8973) and a scythe swing (8056) are both 6; the cast goes first in the tick, so ours showed the
  cast, the game the swing: tob-recorder, thrall cast spotanims (1873, 1852) on a tick showing 8056 124 times. NPCs keep
  the old rule (first stays on a tie). Timing is unchanged; only which animation shows.
- Imp thralls (the owner, 18 Dec): the Impish whistle (obj 33365, `::item 33365`; Blow) turns your thralls into the
  League VI imps (npcs 15701-15709), as the main game's cosmetic override does: same spells, hits, timing and reach, with
  the imps' looks, attack and spawn animations, projectiles (3730 magic, 3734 ranged leaving from 110) and sounds (the
  tick after the attack animation, the magic bolt's flight a tick later). tob-recorder: 1,769 magic, 258 ranged and
  352 melee imp attacks; an imp's projectile has the ghost's/skeleton's delay and flight (1,663 of 1,663 on the
  animation's tick). They are thralls to Bloat (no speed flip). The toggle is `varbit.tob_practice_imp_thralls`
  (bit 6 of `varp.tob_practice`): rebuild the cache. An imp rises with its spawn spotanim (3727 magic, 3735 melee, 3731 ranged) and its spawn sounds the tick
  after (magic 11373 + 11372 on 62 of 70, melee 11387 on 5 of 5, radius 5; no ranged imp was recorded rising, so it has
  none). None of the 65 imps recorded leaving a room showed a despawn animation or sound, so ours leave quietly too.


## Boss deaths: the overkill rule (18 Dec sweep, branch fixes/sweep-1218)

One rule covers when a boss's death starts after the hit that empties its bar, in every room checked:

- **Overkilled**: a hit queued on the NPC after the killing one is still to come - another lands on the emptied bar
  later that tick (it shows 0), or it is dragon claws' second pair. The death starts on the killing hit's tick.
- **Not overkilled**: the death starts a tick later. A 0 that landed BEFORE the kill that tick (a miss) doesn't count,
  and neither does a hit queued before the killing one that is still in flight (a thrall's, a projectile fired
  earlier): it has to land (the owner, 18 Dec: "the hit need to land before he dies, not just be queued"). A hit
  landing on the extra tick shows 0.

Counts from tob-recorder, death start against the killing splat (`ok_split.py`): a 0 after the kill - Maiden 132 of
133, Bloat 45 of 45, Sotetseg 15 of 15, Vasilias 20 of 20, Verzik P1 10 of 10, P2 18 of 18, P3 12 of 12, all with
the splat. Dragon claws: a kill by the first pair, with the splat 6 of 6 (Bloat 12-16 13:18 and 13:36, Maiden 11-23
04:12, Verzik P3 11-08 12:57, P2 12-16 13:36, Vasilias 12-15 11:20); by the second pair, a tick on 3 of 3. A thrall's
hit in flight at the kill (it lands the tick after and shows 0): a tick on 4 of 4 (Maiden 11-10 04:55, 05:32, 11-14
22:36, Bloat 12-05 11:18). Nothing else coming: a tick on (Maiden 14, Bloat 6, Sotetseg 3, ...). Four kills with the
splat and no 0 remain where a later-fired projectile may have been in flight (Vasilias 11-14 22:06, 12-14 21:35,
12-05 11:18; Verzik P3 11-13 03:57, 11-28 03:26; P1 12-05 11:47) - consistent, not provable from the recordings.

Dragon claws' four hits, as the owner put it (18 Dec): "If it dies to the second pair of hits, it's a tick later
than dying to the first. That's correct. If the first of the two later hits kills, the second of the two later hits
can invoke". So: first or second hit kills - the second pair is still queued, death with the hit; third hit kills -
the fourth lands on the emptied bar that tick, death with it; fourth hit kills with nothing behind it - a tick on. In
the three recorded second-pair kills the last hit did the killing each time (Bloat 11-13 04:35 splats 3, 9, 6;
Maiden 11-08 12:57 9, 1; 11-26 14:03 11, 12), so all three are the "a tick on" case. Scythe's three splats, the dual
macuahuitl and sulphur blades follow from the same queue order (`OverkillTest`).

In code the test is the queue's order: `NpcQueueList.queuedAfterCurrent` (an entry after the one being processed),
kept per tick in `Overkill`.

Code: `SoloRoom.noteHit` / `overkilled` (fed by `SoloLand`), used from `BloatSolo.late`, `SoteSolo.late`,
`VerzikSolo.late`; `MaidenSolo.land` and `XarpusSolo.late` keep their own flags and also count a hit still queued.
Replays force the recorded death tick, so they can't show this; it rests on the counts (`boss_death.py`,
`md_death2.py`, `ok_ctx.py` in the sweep notes).

**Nylocas Vasilias** follows it too, with one more condition the owner pointed to (dragging him): his death can't
start sooner than 3 ticks after his last step. 42 boss rooms, death animation against the killing splat: overkilled
and still, with it 20 of 20; stepped 2 ticks before the kill, a tick on 2 of 2 (12-14 21:24, 12-16 13:18); the tick
before, 2 ticks on (12-15 12:04); not overkilled, a tick on 13 of 13 (two of them stepped 2 ticks before), and 3 on
after a step on the killing tick 2 of 2. Stepping doesn't delay Bloat (2 of 2 overkilled while walking, with the
splat) or Verzik in P3 (4 of 4). `NyloSolo.late` / `bossDie` (`bossMoved`, `BOSS_DEATH_AFTER_MOVE`).

Verzik's P1 and P2 ends follow the rule as well: P1 10 of 10 and 11 of 12, P2 16 of 16 and 4 of 5
(`VerzikSolo.late`: `p1End` / `p2End`).
