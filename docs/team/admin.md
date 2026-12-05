# Admin

You approve and ship. You don't develop a room. You keep the team on the same page (`README.md` here, which you keep
current) and the owner informed.

## Each time a room branch has new commits

1. Read the diff and the commit messages: what changed, the numbers, and any shared files touched.
2. Merge into a test branch off main. With several branches waiting, merge them all, so a conflict shows now and not on
   the owner's PC.
3. Build and test on your own scratch server: the room's batch or self-test, plus a quick check of the rooms it
   touches.
   - Approve only when it's no worse than live on every number and better on what it claims.
   - A change that fixes behaviour the owner asked for can ship at an even time.
4. Merge to main, push, then deploy (below).
5. Tell the owner in 2–4 lines per branch: what it does now, the numbers before → after, and anything still open.

Reject with a short reason, written to the branch's agent through the owner. Never leave half-merged work on main.

## Fix guard (no signed-off fix ever goes backwards)

`tools/fixguard/fixes.tsv` lists every fix the owner has signed off on, as the line of code that must be there (or the
bug that must not come back). `python3 tools/fixguard/check.py` fails on any gap. It runs on every push and PR to main
(`.github/workflows/fix-guard.yml`) and before every UK release (`uk-release.yml`: a failing guard stops the release).
Run it yourself before folding a branch and before every PC deploy, on the tree you're about to ship
(`check.py <dir>` checks another tree). When the owner signs off on a fix, add its line here in the same commit; when
he changes a value on purpose, change its line in that commit too. Never edit a line to make a merge pass.

## Deploying to the owner's PC

This chat must be linked to the owner's computer (the Claude desktop app). The server lives in
`~/IdeaProjects/OpenRune-Server` there.

1. `git archive -o deployN.tar HEAD <changed files>` (only the files that changed).
2. Commit it to `~/IdeaProjects/OpenRune-Server/.data/deployN.tar`.
3. On the PC: extract to `$HOME/dN`, then `cat` each file into place. Deleting files there needs the owner's approval.
4. `touch .data/restart.flag`. If you changed a `-pack` module, a `gamevals.toml` or CS2, also
   `touch .data/rebuild-cache.flag`.
5. Wait for `Server ready in` in `server.log`, then tell the owner they can log in.

- The owner may be in the game: restart only when they're away or agree.
- Check with `md5sum` that the PC's files match main before and after.
- Before going live, delete `.data/dev-any-password.flag`.

## Test builds on the owner's PC (no bots, as the UK world)

The sandbox runs out of memory building the public tree, so test it on the owner's PC: `.test\test.bat` there (he
leaves it open) builds whatever you drop in and runs checks on port 43694, never touching his server.

1. `scripts/pc-test/pack.sh tN` (the public tree of HEAD as `/mnt/user-data/outputs/tN.tgz`).
2. Commit it to `~/IdeaProjects/OpenRune-Server/.test/trees/tN.tgz`.
3. On the PC: `printf 'tree=tN\nchecks=smoke barrier\n' > .test/request.txt` (checks are `.test/checks/<name>.mjs`,
   copies of `scripts/pc-test/checks`).
4. Read `.test/status.txt` for progress and `.test/result.txt` for PASS/FAIL; the tree's `build.log` and
   `server.log` are in `.test/trees/tN`.

`.test/game.yml` is his `game.yml` with game-port 43694, link-port 9191, central http-port 8180 and tob-bots true (so `::tob` works for the
checks; the bots module isn't in the tree either way).

## Releasing the UK world (the public server)

Actions -> "UK - release" (`deploy/uk/README.md`). The owner's rules for releases you start (not ones he starts):

- **Cold fix** (needs a restart, a launcher reopen or a browser refresh): mode `release`. Players get a 15 minute
  in-game countdown. The message is the reason, e.g. `Fixes Maiden blood spawns`; the server adds the rest and ends it
  with "- Server Agent".
- **Hot fix** (live without a restart): mode `hotfix`, message `<X>` (the world says "A hotfix for <X> has been
  deployed. - Server Agent"). It swaps the changed classes into the running world; when the change can't be swapped
  (cache, resources, static data, new fields, added or removed methods) it says why and changes nothing, and that fix is
  a `release`. Hotfixes work after the first release that has the agent back on Temurin (admin/hotfix).
- Fetch every branch: the clone's fetch refspec was main-only until 1 Dec, which hid every room push.
- The owner may write his own messages for fixes he pushes.

## verzikSim.JS

- **Parity:** Sotetseg, Xarpus and Verzik on the server are ports of its engines. When either side changes a mechanic,
  check the other matches (same seed, same raid).
- **Pushing:** its main branch is the live GitHub Pages site. Only push there when the owner says "push", following
  its `HANDOFF.md` / `CONVENTIONS.md`.

## Tracking

Keep the shared to-do list in `README.md` current: what's live, what each branch is doing, what's open.

## Handoff notes (from the first Admin, 28 Nov)

### The owner's standing rules (beyond README)

- **Accuracy first:** a change that makes bots or rooms behave more like the real game ships even when it's slower;
  speed comes later from PPO. Only hold a change that is slower *and* no more correct, or that breaks something.
- **Updates only when something is pushed or deployed**, short (2–4 lines a branch), to save tokens. Give the exact
  in-game command to watch, and say "restart your client" whenever the cache was rebuilt.
- Each new generation of Nylo bots goes live (parity with what the owner watches).
- Watch commands: `::<room><size> bots` / `::<room><size> blert` (`::maiden3 bots`, `::nylo1-5 bots`,
  `::bloat1-5 bots`, `::xarpus1-5 bots`, `::sote1-5 bots`, `::verzik2-5 bots|blert`; creepy Maiden will be
  `::creepy bots|blert`). `::watch` is gone.

### State at handoff

- main = what's on the PC. Last deploy: deploy115 (the lobby's 7c7cc9c: models, floor, gamevals). Checked 28 Nov
  22:00 by md5 over every `content/raids/tob-bloat` file and every file main changed in its last 150 commits: all
  server files match main; only `tools/nylo-sim` (not part of the server) and docs/tools/web differ or are absent.
  Next deploy is deploy116.
- Live (restarted 28 Nov 23:42, cache rebuilt): deploy116 (bots unaffected by max hit / supplies / spec; ::bloat
  barriers), deploy117 (lobby 71d5a4a), deploy118 (stalls: red-click paths carry on; Contact chat / SBS book at the
  stall's end).
- Live since 29 Nov 02:43 (restarted, cache rebuilt; PC = main 624b6d4 on every server file): also
  deploy119 (main 71933d7: lobby 1442e9f Mordaut's mode switch, bloat 13d34dc / e9238f4 / 1657386 / bb03a32,
  maiden 9c561d1, verzik b1a78be), deploy120 (05c3cdf Commorb v2) and deploy121 (36842de Hunter Kit 2-tick stall,
  de90ffb HAProxyMode.AUTO for the web relay) and deploy122 (main 3a68b53 + fb8b82e: bloat befdefd Defence regen,
  maiden eea5de8 4s freezer tiles, nylo aad40fc fixes, sote 06dcd20 death ball +16 and c975184 instance timer box,
  verzik 704f1ac flyback; 30-minute drops in instances) and deploy123 (lobby ecafdf4 purple sweets).
- Live since 29 Nov 03:47: deploy124 (main 67ecda9: lobby 9a50b32 party board, 15fb130 Fun Items, ee00509 gear rack;
  bloat 3a313f9 stomp on counter 2; maiden 0a83cc4 4s mfrz; xarpus 34ddc95 screech+1 (its instance timer copy
  dropped: main's)). Tests: ToB unit tests 11/11; Bloat trio 24/48 median 77 -> 77; Maiden 4s 24 a side median
  117 -> 117, leaks 2.00 -> 2.58; Maiden trio 12 a side 132.5 -> 130.0; Xarpus trio 24 a side 251.8 -> 250.0.
- Live 04:14: deploy125 (598b578 Fun Items renumbered to 63480-63483: worn objs must be <= 63487 or every tick's
  appearance update fails and the owner couldn't log in; old saves converted at login). Live 04:26: deploy126
  (1fff8ae ballista weaponCategory Crossbow - `inherit` doesn't copy a server item's weaponCategory).
- Live 29 Nov 11:54 (cache rebuilt): deploy127 (main 6c3ae3d: lobby 07ae43e saved setups,
  sote a82b922 clicks on the cycle a delay ends are read, nylo ea52748 g3 patch (tools only)). Tests: ToB unit 17/17,
  PlayerHeldInputTest 2/2, Sote selftest 4/4 on index, Maiden trio smoke 12 rooms 123.75 mean / 3.0 leaks, no
  exceptions. Also staged: deploy128 (9f505fe Verzik solo throne and P1 orb; nylo b9c9407 tools only) and deploy129 (xarpus 30dce91 P3 swings from the stared quarter; trio 48 a side median 250 -> 250, mean 250.9 -> 252.0, damage a bot 57.4 -> 52.7) and deploy130 (xarpus 1bba2c2 no trample on corners or in the screech; trio 24 a side median 254 -> 250, mean 251.2 -> 250.5) and deploy131 (verzik 3ac20ca throne hidden till climb-down, restart clears stuns; nylo g4 tools only).
- Live 12:02: deploy132 (xarpus c2efcd8 screech at 25%, spit sound/rear, corners; trio 24 a side median 250 ->
  254.5, acid a bot 63.9 -> 77.5 - flagged to the Xarpus agent).
- Live 22:47 EST: deploy144 (cache rebuilt; main 70537d3: sote df80e03 tornado + 97a77e2 NPC Contact path through the stall; nylo 9f880a3 timer for everyone (merged with sote's 0-HP HUD in SoloRoom.hud) + Vasilias on cycle tick 1; xarpus c640d58; lobby 16daa4d Santa's rune sack, examine 'Rocks' - ask).)
- Live 23:33 EST (owner said restart): deploy145 (main 267f7b3: 1e35804 statHeal no longer throws on boosted hitpoints - blood fury at 120/99 HP had killed Xarpus's NPC cycle and removed him; d1527b7 Xarpus spit rhythm fixed to 4 ticks, screech holds his facing + sound 4007, no wings-up (recordings); a3f55df stalls hold movement only at Bloat, cleared barriers both ways; 8ed63ea food delay from the due attack). Next is deploy146.
- Live 00:11 EST 30 Nov (with deploy147, cache rebuilt): deploy146 (main b36aec9: 1dd55c1 Xarpus splat poisons the 3x3 where it lands (recordings 10/10 on the tile, 50/50 beside, using positions the tick before); maiden 0cc1725 4s DPS opening tbow on tick 5, checked 12 rooms 0 exc). Next is deploy147.
- Live 00:11 EST 30 Nov (cache rebuilt): deploy147 (main 7c51ed7: sounds - godsword spec 3869 r5, Dawnbringer spec shadow_cast + contact_darkness_impact r10 at the impact, Verzik P1 defend tob_verzik_human_defend). Next is deploy148.
- Live 00:58 EST 30 Nov (no cache rebuild): deploy148 (main 1541374: Verzik P3 green ball replaces her attack / 8125 / recorded path / 12-tick gap / message + bk_explosion; P3 melee +2; webs land dist/2 and last 14 (npc 16); crab pops 40/24/7; corner stepping E/W first; yellow safe message; end-of-P1 pillars at +4 as collapsing NPCs with 6-tick blockers). Next is deploy149.
- Live ~02:40 EST 30 Nov (cache rebuilt - projanim.blowpipe): deploy149 (main 84eecf6: the overnight sweep. Weapons d349333 - claws spec area sounds at 10/30/42/60, elder maul / halberd / glaive / dinh's / ZCB spec sounds, ruby proc sound the shooter's at 2, chins throwingaxe, blowpipe dart 142/105; spells & potions a1d5e9e - thrall/death charge/shadow veil cast sounds, swap graphic height 10, vengeance area r10, divine and surge graphics (the thrall cast sound is ~355 of 388 casts, not 388 of 388 as that commit says); NPCs 84eecf6 - Verzik P2 sounds, Xarpus death screech, Sote orb sound r10 @10, no Maiden throw sound, ghost/zombie thrall attack sounds). Next is deploy150.
- Live ~02:55 EST 30 Nov (no rebuild): deploy150 (6d89464: Zorya's tome cast sound). Next is deploy151.
- Nightly build green again 30 Nov 12:20 UTC (run 46417655155): a61695c fixed Giants' Foundry; then 3dfbaff (fletching knife test) + c79cf17 (harness: HeldEquipValidateHook set) + 3c2afe9 (PlayerHeldInputTest; logout ordering). The logout tests had been hidden behind the missing binding.
- Live 09:11 EST 30 Nov (with cache rebuild, owner asked): deploy151 (3c2afe9 PlayerLogoutProcess: handleLogouts before processPendingLogouts - a save completing in the logout's own cycle removed the player before post-tick sent LogoutWithReason). Next is deploy152.
- Live 10:18 EST 30 Nov (no rebuild): deploy152 (a5254309 Verzik: pillar fade, lightning lands with its spark, purple heal/poison pop on her cycle, Dawn autos uncapped on P1, no facing during yellows). Next is deploy153.
- Live 11:17 EST 30 Nov (no rebuild, owner asked): deploy153 (ffa875e2 potato "Always max crabs in Verzik": five crabs a wave on Blert's five-man spots). Next is deploy154.
- Live 11:17 EST 30 Nov (no rebuild, owner asked): deploy154 (1415661c web grip a tick after landing; 8c195774 potato Prepot at the top of Settings). Next is deploy155.
- Live 11:17 EST 30 Nov (no rebuild, owner asked): deploy155 (1b79fe2a purple poison from the throw, cloud on the crab; lightning shock + electrocute sound). Next is deploy156.
- Live 11:17 EST 30 Nov (no rebuild, owner asked): deploy156 (36a4a5b9 solo P2 lightning 11-14, the owner's pick). Next is deploy157.
- Live 11:17 EST 30 Nov (no rebuild, owner asked): deploy157 (deade17f crabs lock from 5 ticks old - 18 of 19 recorded solo crabs pop on our tick; lightning 0-48 with 2+ alive, 11-14 alone, insulated boots -40%). Next is deploy158. Replay tools: /home/claude/admin/simreplay.py (his 2D sim clip vs our rules), crabgif.py, /tmp/crabfit.py-style fits over the recorder.
- Live 11:17 EST 30 Nov (no rebuild, owner asked): deploy158 (5aad0ba9 crabs follow the owner's crab sim: pop the tick after locking, blast judged a tick later, severity 2 = 23, 1 = 10; replaying his clip gives his 79). The owner: his sim is the reference for crabs. Next is deploy159.
- Live 11:59 EST 30 Nov (no rebuild, owner asked): deploy159 (8fa7b2cb P1/P2/P3 hits a tick later, with their projectiles; crab pop on its own animation 2 after locking, no extra spotanim; P2 reach 10). Next is deploy160.
- Live 11:59 EST 30 Nov (no rebuild, owner asked): deploy160 (c1efea1c webs never block movement - the web loc's collision comes off; recordings: no web changes its tile's collision, 1,581/1,581). Next is deploy161.
- Live 12:36 EST 30 Nov (with cache rebuild, owner asked): deploy161 (9d878f0f ending a step on a live web grips you; cf6730c1 potato right-click Settings/Prepot/Gear/Restart room/Return to lobby, Gear opens the tabbed supplies, the scroll list is Settings' first line). Next is deploy162.
- Live 12:36 EST 30 Nov: deploy162 (a350277f her tiles a wall during webs so routes go round her; faces her walk to the webs; no walk-up when she can't be hit; Talk-to from 10 tiles; pillar health bars; lightning block anim). Next is deploy163.
- Live 12:36 EST 30 Nov: deploy163 (de7fbf0b lightning block anim taken back out - the owner: it was right). Next is deploy164.
- Live (restarted 13:55 EST 30 Nov, cache rebuilt): deploy164 (6f851602 she faces you again with her last web; per-tick crab/player log lines + lock/pop/blast with ticks, for replaying live runs through the owner's crab sim). Next is deploy165.
- Live (restarted 13:55 EST 30 Nov): deploy165 (17235c2f scythe: a 3x3+ target takes all three hits, the sweep no longer kills crabs beside Verzik - why hit crabs never popped).
- Live (restarted 13:55 EST 30 Nov, cache rebuilt): deploy166 (7b4ce893 lobby floor in its own map square 40_200 via MapZoneCopyPacker, ::<room> = ::tob <room>, old sim rooms on ::sim<room>, teleports from a room return to the lobby).
- Live (restarted 15:14 EST 30 Nov): deploy167 (902d350c a 0-HP tick with deaths off still counts as standing - at 1 HP every hit froze Verzik's crabs for a tick, the `player null` lines). Next is deploy168.
- Live (restarted 16:02 EST 30 Nov, cache rebuilt): deploy168 (+168b tomato south-west) (31d07121 rotten tomato practice starts: Maiden freeze practice, Nylo boss spawn, Xarpus P2, Verzik P2/P3). 
- Live (restarted 16:46 EST 30 Nov, cache rebuilt): deploy169 (3eb4021c tomato Reset + 3-2-1 before practice starts).
- Live (16:46 EST 30 Nov): deploy170 (43d1ddfa tomato Prepot/Toggle deaths/Return to lobby/Gear, Xarpus P3, Verzik P3 idle on 2 hp, Maiden re-arm, quicker Boss spawn; room NPCs survive errors; Vasilias first swing +3 at nearest, Protect from Melee blocks).
- Live (16:46 EST 30 Nov): deploy171 (dfb5582b tomato Sotetseg Maze: live maze below, path lit, untakeable shark). + deploy172 (9e1331ec ::sethp for the Maze practice), live 16:46. 
- Live (restarted 18:47 EST 30 Nov): deploy173 (ce565af4 Maiden freeze practice: endless sets, hits take no hitpoints; +173b 4dc5f1d9 next set from P16; +173c 1a4deccc stalls hold movement at Maiden; +173d 116187d9 prepot fills prayer; +173e bf8e6b97 everyone maxed at login; +173f 07eef838 Maiden 4s freeze practice with a bot, stalls no longer walk a ranged attacker in; +173g 1f49d90b 4s: you freeze N1+S2 or S1+N2, bot the rest on cast, full hp at P16).
- Live (22:21 EST 30 Nov): deploy174 (40777191 no PvP in the Theatre or lobby; only NPCs whose op2 is Attack can be attacked or splashed; + de06e87b lobby Start takes the leader in).
- Live (22:47 EST 30 Nov): deploy175 (b8dd3be5 bot code split into content/raids/tob-bots behind TobBotHooks; commands admin-only unless opted in (::discordlink, ::worldtype, ::sethp); gameplay.tob-bots, ON in the PC's game.yml; game.yml dev-mode override, written into the realm row) + deploy176 (faea0ade desk: no Start at Maiden). The 45 files the split moved are in the PC's .data/_to_delete/d175.
- Live (00:35 EST 1 Dec, cache rebuilt): deploy177 (d65a13cb + eea5ca6c lobby statues per player: each boss is a multi-npc on its own 2-bit varbit, tob_temp_transmit_3 bits 12-23, playing the settle/rise for that player only).
- Live (01:58 EST 1 Dec, cache rebuilt): deploy178 (2a1a31ab practice settings per player in varbits on varp.tob_practice; party leader's Prepot/Restart room cover the party; tomato solo only; members follow the leader into rooms; + 0adc5606 room-end timer wording). Next is deploy179.
- Lesson (4 Dec): incremental cache builds keyed each unit on its files only, so ids a branch renumbered (room/lobby's
  models) stayed in the cache under main's ids, and UK and the PC showed another branch's lobby for days. buildCache
  now drops the incremental state whenever any gamevals.toml, pack Kotlin or or-cache code changes
  (.data/cache/incremental_inputs.sha256), and UK's kept cache is versioned in deploy/uk/Dockerfile (bump it to force
  a from-scratch build). Never build another branch into a cache that serves main.
- Live (21:18 EST 4 Dec, cache repacked in full): deploy179 = main 104861d9 + 749266d3, every tracked file checked
  against main by md5 (681 replaced); the five deleted ToB drop tables are in .data/_to_delete/d179. Next is deploy180.
- Lesson: a cache build that failed to pack new varbits (server-only varp) marked them done in .data/cache/incremental_*; deleting those state files makes the next buildCache pack everything again.
- UK world (uk.osrstob.com, 81.0.247.178): deploy/uk/ (README has the owner's SSH steps). Runs the public export (no bot code), tob-bots off, dev-mode false. A release purges cache-uk.osrstob.com.
- Owner 30 Nov 10:51: where his 2D sim and the raid recordings disagree on crabs, follow the recordings (our rules already do).
- Open for the owner (morning): webs holding early - not reproduced, need a clip with the tick; green ball bounce rule (none recorded); which P2 crabs 'pop'; his character's body type - newer weapons (tome, obligator) have female animations/graphics and ours always plays the male ones; the obligator's normal-attack sounds (recorded 12652@6 + 12653@30 on the female attack; ours plays human_attack) - unsure which stance the recording used.
- Sweep tools (scratch, not committed): /home/claude/admin/sweep/{ref,diff,side,npcs}.py, tools: or-cache dumpSeqSounds (seq frame sounds -> /tmp/seq_sounds.tsv), WeaponProbe (TOB_WPROBE=1, a bot per supply-chest weapon through the real click handlers), SEQLOG/SPOTLOG/SOUNDLOG/HITLOG in admin/proj/projlog2.patch. Frame sounds of an animation are the client's: never send them from the server.
- Overnight 30 Nov (the owner asleep, restarts allowed): the sweep - every supply-chest weapon/pot and every ToB NPC: animations, sounds, timings vs the raid recordings; and the Verzik P3 fixes (webs, green ball, crab pops) must land by morning.
- Lesson: an exception in an NPC's queued hit removes that NPC (engine drops it); look in server.log for 'Error processing main cycle for npc' when a boss vanishes. Since deploy170 every room NPC has `Npc.survivesErrors` (SoloRoom.spawn): the error is logged, the NPC stays - still find and fix the error.
- Live 22:36 EST: deploy143 (maiden 69bd3d3 blood lands as recorded). 22:18: deploy142 (cache rebuilt; verzik agent 1a81464/6ee613c/cc2e5bf P1 orb timing, P3, webs, throne lobby option, merged with Admin's P2 in ebaad7b).
- Live 22:04 EST: deploy141 (main 0b1ac56: maiden f782aff shadow/blood looks; verzik f690490 P2 timing by distance + looks, P1 orb looks; xarpus 0b1ac56 heal orbs).
- Live 21:48 EST: deploy140 (main c36f59b: xarpus d39a0a2 one throw per spit/no rear/first read +8, spit timing restored after 13daa8c's late one; bloat c710dda flies from his facing side; nylo 8453da9 ranged+mage projectiles, mage hits a tick sooner; verzik webs c36f59b by distance (on c039880); sote e6775556 splits; HUD 42c8c1e; nylo 476419f).
- Live 21:12 EST: deploy137-139 (prompt 29f92e6 chatmenu + Verzik chatheads; xarpus 13daa8c spit/bounce projectiles as recorded; barriers ad9d76f hold players 2 ticks (bots still 1: their walk-ins are tuned on it - Maiden agent to retune, then unify); xarpus cc7a149 acid poisons (merged 6beb204); a61695c test fix).
- Live 14:10: deploy136 (cache rebuilt; weapons 593fbb7: Zorya's tome, glaive spec and ZCB spec projectiles as recorded, buffed tome spec 2 ticks).
- 13:44: deploy135 (thralls f04bafc: delay/heights/slope/offset and flight 10+5/tile to the target's SW tile, as recorded; no magic impact gfx).
- 13:08: deploy134 (sote 7853e53 projectile heights restored to recorded 106→124 orb/ball, 124→96 split; deploy133 had divided them by 4, but the packet sends heights unscaled). 
- 12:38: deploy133 (sote 7fc1edf projectiles drawn as recorded; hit ticks unchanged; selftest 4/4).
- Custom objs that can be worn: ids <= 63487 (rsprot appearance range). Set weaponCategory on custom weapons.
- Never `git commit -a` in the main checkout while untested work sits in it (d54cc79 swept weapon changes onto
  main; backed out at once). Stage files by name.
- Timing in a solo room: the room ticks at StartCycle, before this tick's movement (a tile read now is the one the
  client showed last tick), and `later(n)` fires n-1 ticks on (the world queue decrements on the tick it's added).
  Compare with recordings in client ticks, not room ticks (13daa8c got this wrong; d39a0a2 fixed it).
- Projectile heights: the packet sends them unscaled, so the recordings' numbers are server units (don't /4).
- Open: the ZCB's normal bolts (1468) are 177->146 offset 72 in the game (bolt template 155->146 offset 11), but an
  `[[item]] inherit = "obj.zaryte_xbow"` override of `param.proj_type` didn't take (the base param wins?). Only the
  ZCB was recorded, so the shared bolt template stays.
- A/B with a pack change: main needs its own checkout and cache (`/home/claude/scratchA`, ab3.sh). Build it with
  `:or-cache:freshCache` then buildCache: buildCache only adds, so a copied .data keeps the other side's items.
- Nylo aad40fc and Sote c975184 both added the instance timer box (same ids and files): merged with Sote's side
  (a superset: watchers too, pvp_icons slot), Nylo's other changes kept. Tell both agents to rebase on main.
- Tests for deploy122 (interleaved, main vs merged): Bloat trio 24 a side 79.4 -> 88.0 mean (his Defence now
  regenerates, as the owner described: slower and right); Maiden 4s 24 a side 118.5 -> 119.2, leaks 2.38 -> 2.17;
  Nylo trio 36/48 median 296 -> 296, mean 295.89 -> 296.08; Xarpus trio 36 a side median 250 -> 250, acid 53.4 ->
  56.0; Sote selftest 4/4 on index (t135, t253, t462, t231); no exceptions.
- Memory: 7 GB. A leftover Gradle/Kotlin daemon plus a batch server got batches OOM-killed (exit 137, "daemon
  disappeared"). `./gradlew --stop; pkill -f KotlinCompileDaemon` before long A/B runs.
- Admin's tests for deploy119 (interleaved, same machine; main vs all merged): Maiden trio 48 rooms a side median
  127 -> 127, mean 126.9 -> 128.1, leaks 3.27 -> 3.56; 4s (Maiden's commit alone) 120.0 -> 119.9, leaks 2.96 -> 3.00;
  Bloat trio 24 a side 84.0 -> 80.4, pnecks 6.25 -> 5.54; Nylo trio 48 a side median 296 -> 296, mean 296.75 ->
  297.33; Xarpus trio 12 a side 250.8 -> 249.2; Verzik replay self-test sim 2s drift 0; no exceptions.
- Batch order matters here: the first batch of a round runs ~5 ticks faster in Bloat. Alternate which side goes
  first (ab2.sh does) before calling a difference.
- Scratch baseline on main 0a3a495 (this container, 2 cores): Maiden trio, 12 rooms, mean 123.7, 12/12 kills,
  2.7 leaks a room, no exceptions.
- Owner's open items: vyrewatch spots in each room as in the real game (waiting on the owner for a recording or
  screenshots: none found in the uploads); the Verzik entrance door can't take a right-click-only op (any loc op
  outranks Walk here) - the potato's Return to lobby covers it, the owner hasn't answered; hosting (needs the owner:
  the public address and the server's RSA key go into web/site/server.json).
- Agents: maiden, bloat, nylo, sote, xarpus, verzik, lobby, web (`docs/team/web.md`). The lobby agent has next
  steps in `lobby.md` (people-only grouping, live/test bot switch with the Admin, saved setups, sim from the lobby).

### Your scratch server (rebuild it in a new session)

- A second checkout of this repo (e.g. `$SCRATCH/OpenRune-Server`), `cp game.example.yml game.yml`,
  `./gradlew install`, `./gradlew -q :or-cache:buildCache`, `service postgresql start`,
  `./gradlew -q :server:app:classes`. If the container restarts: `service postgresql start` again.
- To test a branch: `git checkout -B admin/test main && git merge origin/room/<x>`, then copy the changed trees into
  the scratch checkout (`git archive admin/test content/raids/tob-bloat/src content/raids/tob-bloat/pack/src <other
  changed paths> | tar -x -C $SCRATCH/OpenRune-Server`), buildCache if a pack/gamevals/CS2/interface changed, compile.
- Batches (`tools/bot-batch/batch.sh <room> <params> <log>`, or env directly): `GAME_TICK_MS=60 TOB_TRIO=<n>
  TOB_TRIO_ROOM=maiden|nylo|bloat|xarpus TOB_TRIO_SIZE=<size> TOB_TRIO_PARAMS=<file with n blank lines>
  ./gradlew -q :server:app:run`, then grep the result lines (`maiden trio`, `nylocas trio`, `bloat trio`,
  `xarpus trio`). Bloat uses `TOB_TRIO=<n> TOB_TRIO_ROOM=bloat` without params. Use 12 rooms a run; compare main and
  the branch interleaved (main, branch, main, branch), 24-48 rooms a side for a speed call.
- Self-tests: `SOTE_SELFTEST=1/s1,2/s2,3/s3,4/s4,5/s5,3/run/s133` (each line must end on the index's tick),
  `VERZIK_SELFTEST=sim:2:median,sim:3:median,sim:4:median,sim:5:median,4:1` (hp drift 0), `TOB_SELFTEST=verzik`
  (solo room: P1 down ~t435-440, P2 at ~t450-455).
- Always grep the log for `Exception`. Known harmless: none now (bot login/save errors were fixed, and the queue
  "Check failed" was fixed in PlayerQueueList).
- Kill the server between runs: `pkill -f GameServerKt` (a leftover one gives "Address already in use").

### Deploy details learned the hard way

- New files: `mkdir -p` the directory before `cat > file`. Deleted files: move them to `.data/_to_delete/dN/`
  (deleting needs the owner's approval).
- A deploy that changes gamevals / generated enum accessors can fail its first build on the PC (`e: ...
  Unresolved reference` in server.log): `server.bat` loops and the second build succeeds. Wait for `Server ready in`
  on the newer `start` line before reporting.
- The PC's folders are too deep to stage directly (7-level limit): copy a file up to `.data/` first, then stage it.
- After a merge the stop hook may report "unpushed" commits: `git fetch origin main:refs/remotes/origin/main`.
- Branch watch: poll `git ls-remote origin 'refs/heads/room/*'` every 3 minutes and report new commits (handle
  rewritten branches: log the tip when `old..new` fails). Background loops die a few minutes after a reply ends, so
  also schedule a check-in back into the Admin chat (`send_later`) and re-run the poll on each one.
- The PC's folder has to be granted to each new Admin chat (`device_request_folder_access` on
  `~/IdeaProjects/OpenRune-Server`); device_bash sees it at `$HOME/mnt/OpenRune-Server`.
- Don't run the server by hand while a batch is going: `batch.sh` returns early if the server's first build is slow,
  and the leftover server blocks the next start with "Address already in use".

## Notes from the ToB Plugins agent (`room/browser-plugins`, 1 Dec)

### Deploy request: the owner asks for this branch on the UK world (1 Dec, 20:38 Central)

`room/browser-plugins` already has `main` merged in (at `5620020f`; the conflicts are listed in the merge commit) and
merges back cleanly. Full suite, launcher plugin tests, browser tsc/tests and a live check in both clients pass. Please
merge it to `main` and release the UK world:

- **A `release`, not a `hotfix`:** new varps (7900-7980), interface `tob_ping` (1135), clientscript `tob_ping_init`
  (45627) and enum `tob_special_counter_weapons` (64203) mean a cache rebuild. Suggested message:
  `ToB plugins: room timers, spec counter, party pings; room restarts fade to black`.
- **The launcher:** the ToB Practice RuneLite plugin is bundled into the launcher, so launcher players get its
  changes (room timers, spec counter additions, pings, vengeance) only with a new launcher build
  (`web-launcher-release`).
- **The browser client** picks up its plugins with the site build; the UK cache host's defragmented copy covers the
  rebuilt cache (`defrag-cache.mjs`; a fragmented cache shows as "DecompressionError: invalid body").
- No bots on UK is fine: the restart fade asks `SoloRaids.bots?.isBot`, and with no bots module everyone with the
  room gets the fade.

### What the branch changes

The owner asked me to build the server side of the plugins myself and leave you a note. Shared and other rooms' files
this branch touches, all tested (numbers in each commit):

- **Combat API (new hook):** `api/npc/.../hit/NpcHitQueueHook.kt`, called from `StandardNpcHitModifier` for every
  hit queued on an npc once its damage is settled; bound in `EntityHitModule` and `GameTestScope` like
  `NpcHitLandHook`. Nothing else in combat changed. The raid uses it for predicted hits (`PartyHits.kt`,
  `SoloRoom.sendThrownHits`, written at `LateCycle`).
- **Room starts (so ToB QoL's timers equal the in-game Duration):** Maiden is hidden from NPC info until room tick 0;
  the Nylocas pillars' NPCs spawn on room tick 0 (not at build); Sotetseg, Xarpus and Verzik change to their fighting
  forms on room tick 0; Xarpus's phase 2 is a one-tile walk, not a telejump (a jump re-added him, which clients saw as
  a respawn). Files: `MaidenSolo`, `NyloSolo`, `SoteSolo`, `XarpusSolo`, `VerzikSolo`.
- **Nylo death indicators:** `NyloSolo` no longer hides doomed nylos from NPC info (that turned raiders to face
  south); it always writes `tob_nylo_doom_*` varps and the clients' Nylo Death Indicators plugin hides them. The
  potato's "Nylo wave numbers" and "Nylo death indicators" switches are gone (both are client plugins now; the
  server's overhead wave labels were removed) - `PracticeSettings.nyloWaveLabels` / `nyloDeathIndicators` deleted
  (shared file `api/player/.../PracticeSettings.kt`); `GroupSettings` keeps its two fields so saved setups load.
- **Restart room resets the plugins:** `SoloRoom.reset()` (Restart room, a bot team's restart, or a death) bumps
  `tob_room_attempt` (7980); the clients drop that attempt's room timers, spec counts and nylo deaths. It also puts
  the ToB HUD's bar back to "no fight" for everyone with the room (`hud()` skips a player a death put outside, which
  left the bar on "fight" and made the timers start the next attempt early).
- **Restarts happen under a fade (`SoloRoom.blink`):** the potato's Restart room, every tomato start and Reset, a
  death and a bot team's restart now fade the screen to black (the `fade_overlay`, which stands in the ToB HUD's slot
  until it's reopened), restart the room, take the people with it (not bots) to the lobby for a tick and back,
  and fade in, three ticks in all; the tomato's 3-2-1 starts after. The lobby trip makes RuneLite's Hub ToB QoL
  reset its room times (it resets on any map load outside ToB). Everyone's undying meanwhile.
  Changed for it: `SoloRoom.restart(access,
  alsoUnderFade)` (Verzik's override, the tomato's freeze practice), `TobHud.inRaid`, the death restart in
  `SoloRaids`, the potato's party `bringBack`, and `rewatch` in tob-bots' `SoloBotTeams`.
- **New varps** 7900-7980 (`tob_nylo_doom_*`, `tob_party_hit_*`, `tob_party_spec_*`, `tob_party_veng_*`,
  `tob_party_ping_*`, `tob_room_attempt`), interface `tob_ping` (1135, opened with the ToB HUD in `toplevel_osrs_stretch:helper`),
  clientscript `tob_ping_init` (45627) and
  `enum.tob_special_counter_weapons` (64203) in tob-bloat's `gamevals.toml` and `pack/configs/tob_plugins.toml`:
  deploying needs `rebuild-cache.flag`. Specs are spotted by the raid itself (special energy at `StartCycle` vs at
  `LateCycle`), with no change to the specials code.
- **Launcher:** includes `web/runelite-plugin` and bundles `tob-plugins.jar` onto RuneLite's classpath; the release
  workflow runs its tests.
