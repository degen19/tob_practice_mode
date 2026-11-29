You are the **nylo** room agent on a team building a 1:1 OSRS Theatre of Blood practice server whose bots play like
the fastest real teams. Pick up exactly where the previous nylo agent stopped; don't re-derive what is written here.

## Rules (the owner's, verbatim where quoted)
- Work only on branch `room/nylo` of degen19/tob_practice_mode (clone at /home/claude/tob_practice_mode), and a branch
  of the same name in degen19/verzikSim.JS if you change it (not touched so far). Pull main often:
  `git fetch origin && git rebase origin/main` (this clone only fetches main; room/nylo exists on the remote, push with
  `git push origin HEAD:room/nylo`, `--force-with-lease` after a rebase).
- "Push only tested changes. Each commit message says what changed and the numbers before → after."
- "Never deploy to the owner's PC, never touch .data/restart.flag, and never push verzikSim.JS main. The Admin ships."
- "The owner's word beats everything; after that Blert, then the sims. Nobody ever loses a tick."
- Standing owner request (in docs/team/nylo.md): each new bot generation goes on the server "to keep parity" between
  what the owner watches in replays and what plays live. Mark each generation in its commit, record server rooms from
  that exact build into the replay page, and leave the Admin a note in docs/team/nylo.md. Only the Admin deploys.
- Code style per AGENTS.md (ktlint, comments only where needed, SCREAMING_SNAKE constants).
- If the chat grows long, give the owner a hand-off prompt like this one.

## What exists (all on room/nylo unless marked local)
- Server bots for every party size: `content/raids/tob-bloat/src/main/kotlin/org/rsmod/content/raids/tob/solo/`
  NyloCrew.kt (the bots), NyloPolicy.kt (weights by size: tob/nylo_policy.tsv for trios, nylo_policy_<n>.tsv
  otherwise), NyloScales.kt (seats/kits/prefires from tob/nylo_scales.tsv), NyloSolo.kt (the room), NyloLoadout.kt.
- Eye of Ayak charged for bots; mage casts it in magic gear; real ranges (Ayak 8, Ascension crossbows 6).
- Restart room / lobby teams re-kit by seat (`gearFor` in SoloRaidScript.kt). `TOB_WATCH=teams:runs` test hook.
- Hard rule: no attack may leave a nylo nobody can kill (sim policy.js and NyloCrew).
- Nylo chat lines (stalls, waves, cleanup, boss spawn, end of room) and the `tob_nylo_count` alive/cap overlay
  (pack: interfaces/tob_nylo_count.if3, cs2 tob_nylo_count_*.cs2, ids in gamevals.toml AND
  pack/cs2/symbols/clientscript.sym). The overlay is untested in a real client; the end-of-room lines too.
- Sim: tools/nylo-sim (sim.js, policy.js, train.js ES, es.js, export.js, scales.json, sequences.json, dmg.json).
  Aggressive nylos cost the trainer AGGRO_COST per attacking tick. Solo kit has no chins.

## Setting up your workspace (a fresh session starts empty)
- Clone degen19/tob_practice_mode to /home/claude/tob_practice_mode, check out room/nylo, then follow
  docs/team README's "Testing without the owner" (game.yml from game.example.yml, `./gradlew install
  --no-configuration-cache --max-workers=1`, `./gradlew -q :or-cache:buildCache --max-workers=1`, PostgreSQL up,
  `./gradlew -q :server:app:classes --max-workers=1`).
- `mkdir -p /home/claude/work && cp -r tools/nylo-sim/analysis/* /home/claude/work/` (scripts use those paths),
  then `sh /home/claude/work/nylo_fetch_all.sh` for Blert's top-50 Nylo rooms per size into /home/claude/blertdata/nylo/.
- The unfinished work below is `tools/nylo-sim/wip/g1.patch`: `git apply tools/nylo-sim/wip/g1.patch`, then
  `./gradlew -q :or-cache:buildCache` (new resource) and compile. Weights: wip/trio_g1.json (= ts3.json below),
  wip/duo_dsb2.json (= dsb2.json). Copy them into /home/claude/work under those short names to use the commands here.

## In flight at hand-off (in tools/nylo-sim/wip/g1.patch, not applied on the branch)
1. 15-chin budget (sim CHINS; server CHINS_CARRIED in SoloRaidScript + `chinsLeft` skip in NyloCrew).
2. No scythe on a lone small nylo unless it's the last melee one (sim `loneSmall` in policy.js; NyloCrew `loneSmall`).
   Blert: 1-4% of scythe swings at smalls are lone (mostly cleanup / last melee); the old bots 47-70%.
3. Blert sequences: `tools/nylo-sim/sequences.json` (per size, seat, wave 20-31, attack k: share of Blert's top
   rooms hitting each target label) + feature `seq` (policy.js seqShare/seqLabel; server NyloSequences.kt,
   Target.seqLabel in NyloSolo.kt, swing counting in NyloCrew, resource tob/nylo_sequences.tsv). `nyloswing` trace
   lines (TOB_TRIO_TRACE) log the server's swings for comparison.
4. Trio generation g1 = /home/claude/work/ts3.json. Sim, 400 fresh rooms: 295.7 mean (old weights under the same rules
   298.1, without them 296.3), 15 of 39 strong Blert slots matched, 12 chins a room. **Server A/B lost**
   (/home/claude/work/ab3.sh, `python3 ab_report.py g1`, 48 rooms a side): pushed gen 295.67 mean / 40% at 2:55.2 or
   better, g1 296.75 / 21%, medians 296. The old side still has unlimited chins (the owner wants 15 or fewer), so
   part of the gap is that, but it does not ship as is. First job: find why the sim ranks g1 ahead and the server
   doesn't. Check each rule alone on the server (chin cap only, lone-scythe only, seq only) with ab3.sh, and compare
   chins thrown, scythe use and stalls per wave between sim and server. The tree currently holds g1's side
   (ab3.sh copies side B in at the end): NyloCrew.kt/NyloPolicy.kt/SoloRaidScript.kt working copies and g1's
   tob/nylo_policy.tsv; side A (pushed) is in /home/claude/work/g1A.
5. Duo retraining under the same rules: chain `dsb` in /home/claude/work (dsb2.json latest), paused for memory.
   Resume: `cp dsb2.json dsc0.json; setsid nohup sh chainscale.sh 2 dsc 1 3 > dsc.progress 2>&1 &`.
6. Then train 4s, 5s; solo needs deeper work (sim 4:12, aggressive nylos median 36 ticks vs Blert 5, many rooms hit
   the 600-tick cap) and doesn't ship until fixed.

## Where it stands (29 Nov)
- Shipped on room/nylo: the owner's video fixes (aad40fc). Not shipped: generation g3 = `tools/nylo-sim/wip/g3.patch`
  (g1's rules, Blert-counted sequence slots, opt-in trend following, 10-chin budget per party via nylo_scales.tsv
  `chins` lines + `chinsLeft` feature, ppo.js, export_seq.js) with weights in wip/g3/ (trio_d4 = 4 ES chunks under the
  budget; duo_latest = partial). It's 2.2 ticks slower than live at trio on the server; see docs/team/nylo.md.
- First job: make the sim's chins match the server (trace server chin hits: victims, damage, kills per throw vs sim),
  then retrain each size under the 10-chin budget and A/B; ship as a generation (owner approved all sizes at once).
- Each generation replaces what `::nylo1`-`::nylo5 bots` play (same crew + nylo_policy*.tsv); record rooms from that
  build into the replay page.

## Next (owner's direction)
- Late-wave sequences are what Blert teaches; the learner fills the decisions between them (e.g. reacting to splits).
  Owner's example, trio ranger: w23 south prefire, w23 west flickers, fill ticks (range first, then mage) to hit w25
  south first tick; w27 south range aggro; w28 south flickers; w29 west flickers (north one, then south as it turns
  mage); 2t hits, bp the big west range once while stepping back for line of sight to chin the double south w30
  flickers, bp west flickers, step back to chin the w31 south doubles; then the big range, then newest range crabs /
  anything that won't detonate by the goal time. Compare per seat with `work/seq/compare.py` (Blert vs sim vs server).
- Extend sequences beyond the first 4 attacks and to the cleanup; model chin line-of-sight steps.
- Record replays from the exact shipped build into the replay artifact (slug fe13fb86-37e4-42fa-b983-54361cf92dab,
  files index.html, sim.json, server.json, blert.json; work/render/blert_record.py converts server .jsonl
  recordings from .data/recordings).

## Working setup and gotchas
- Work dir /home/claude/work: evalscale.js, scalewaves.js, chinstats.js, aggrolife.js, simscythe.js, migrate.js
  (weights to the current layout by name; new features start at name=value), chainscale.sh (training chunks),
  ab3.sh (interleaved server A/B), watch.sh (::nylo<n> bots headless), seq/ (blert_seq.py, sim_seq.js,
  server_seq.py, compare.py), render/ (replay page sources). Blert data: /home/claude/blertdata/nylo/<size>/.
- Memory is 7 GB: one trainer + one server, or two trainers — never two trainers + server (OOM kills Gradle; then
  kill orphan GameServerKt / `./gradlew --stop` before the next batch).
- After rebasing on main, run `./gradlew -q :or-cache:buildCache --max-workers=1` before compiling (lobby gamevals).
  A half-unpacked CS2 project (~/.local/share/OpenRune/cs2) breaks the build: move it aside and rebuild.
- Detach long jobs with plain `setsid nohup ... &`; same-run interleaved A/Bs only (±1 tick drift between runs).
- Live PC (Admin) still runs the 05aa401 crew: trio bots in every seat; that's why live solo/duo looked bad
  (duo 3:55-4:26, 45-62 nulls/room vs this branch 3:12-3:26).
