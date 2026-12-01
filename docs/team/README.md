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

- **Queued for the next release, the owner's call when (1 Dec: "wait for a larger batch").** On main, not yet on
  the UK world or the owner's PC: Maiden's auto drains no stats in the tomato's freeze practices (11da3f1a). Lobby statues and Mr. Mordaut's forms no longer wander (tob_lobby.toml: defaultMode None and wanderRange 0 on
  every form; a cache change, so players restart their client). Return to lobby on the vyrewatch and on Verzik works again with a ranged or
  magic weapon on (a non-Attack op2 no longer starts combat from range). The bosses no longer drop the room books. The party board shows applicants (all five member rows drawn).
  Still open before the batch: Mr. Mordaut's Switch mode flips twice per click on the UK world (two messages, same
  tick; `::tob mode` flips once), and the lobby statues keep animating with it.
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
