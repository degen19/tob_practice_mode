# Lobby and grouping

The way into a raid: a loading lobby where a player, or a group of players, forms a party, picks seats and settings,
and goes in with bots filling the empty seats.

## What exists now (build on it, don't fork it)

- **`solo/SoloRaidScript.kt`:** `::tob <room> | stop | where | mode | start | auto` and `::<room><size> bots` (watch a bot team).
  - Each run is a `SoloRoom` with an owner plus `helpers` (bots or people).
  - `startTrio(...)` spawns a bot crew: `spawnCrewBot`, `refit`, `kit`, `potUp`, `walkIn`.
  - `teamRoles[room]` holds the seat roles.
- **`solo/NyloLoadout.kt`:**
  - `NyloRole` (`Mage`, `Ranger`, `Melee`, plus `Freezer` for the 4s mfrz);
  - `NyloRole.TRIO` / `QUAD`;
  - each role's gear sets for Nylo (`sets`) and Maiden (`maidenSets`).
- **`solo/BotCrew.kt`:** the interface each room's crew implements. `MaidenCrew` and `NyloCrew` are the two crews today.
- **`api/player/.../PracticeSettings.kt`:** practice toggles (no deaths, infinite supplies, Nylo labels...). These are
  global today.
- **Supplies:** `bloat/SupplyChest.kt`, `bloat/SupplyCatalog.kt`, and the `tob_supplies` interfaces in the pack.
  - Items not yet available go in `SupplyCatalog.NOT_YET_AVAILABLE`: sent with a count of 2, drawn greyed with the
    `stop` sprite, refused on take.
  - Fun Items tab: `lobby/FunItems.kt` and `pack/configs/tob_fun_items.toml` (smelling salts, super surge, undying
    phoenix necklace, Charged ballista). The ballista's per-style range goes through `StyleAttackRanges` in
    combat-commons; its style names are written over the combat tab's (`FunItems.relabel`).
- **Gear rack:** Gear opens the supplies window; Spellbook and Pre-pot are in `lobby/GearRack.kt`.

## What to build

1. **Lobby:**
   - a party leader, invites, and joining;
   - a seat per role, each a person or a bot;
   - per-group settings;
   - start, which walks the party into Maiden on the right instance tick (see `walkIn`).
2. **The group config** each room's crew reads. Today's code has no such object; settle its shape with the Admin first,
   then build it here:
   - **size:** solo, duo, trio, 4s or 5s;
   - **seats:** role, person or bot, and the bot's gear sets and spellbook;
   - **per-role options** the owner has named, for example the mage on Lunars with spellbook swap (SBS barrages;
     Death Charge then on the mage too), versus on Ancients without Death Charge as now;
   - **play-along modes**, and the `PracticeSettings` toggles made per group rather than global.
3. **Wiring:**
   - bots spawn per seat with that seat's kit;
   - `crewFor` hands each room's crew the group config instead of today's fixed trio and 4s lists.
   - Rooms without a crew yet just get the people.

## The lobby's models

Every model in the hall is generated. `lobby/TobLobby.kt` and `tools/lobby-models/gen.py` share one layout, so a change
to a position goes in both.

- **`tools/lobby-models/poses/`:** freezes the bosses and the crumbling pillars at their chosen frames into
  `tools/lobby-models/poses.json.gz`. It only needs re-running to change a pose; the steps are in `poses.py`.
- **`python3 tools/lobby-models/gen.py`:** writes the rest from that file:
  - every floor tile, lit by the bosses and strewn with rubble;
  - the symbol, each boss's swirl and light, and the stars;
  - the models, their locs, `enum.tob_lobby_tiles` and the gamevals block.

  Then run `buildCache`.
- **Frozen models carry label 255** on every vertex and face, so the bosses' stand animations leave them alone.
  Effects meant to keep moving (Bloat's flies, Sotetseg's glow, Xarpus's acid while resting) keep their
  own labels and come with every vertex of the unposed model, so the animation turns them round the right points.

## Rules

- **Interfaces look like Jagex's:** see AGENTS.md "Interface design" (steel border, standard components, cache fonts).
  Find the closest shipped interface (osrs-dumps) and copy its structure.
- **Varbits/varps over attrs** for any per-player or per-group state.
- **The room agents own their crews.** You own the config and the plumbing. If a crew needs to change to read the
  config, keep that change minimal and say so in the commit.

## From the Admin

- **b778219 is held, not deployed.** With the lobby up, the six wandering bots (character ids -1 to -6) are saved like
  players: `AccountSavingService` writes their varps, and every save fails on the `character_varps` and
  `activity_logs` foreign keys (24 `BatchUpdateException`s in a 12-room Maiden batch, none on main). Keep the lobby
  bots out of account saving and the activity log, the way the raid crews' bots are, then push again. Still there in d802b01 / 641f17d. The lobby's bots come from `RaidBots.spawn` like every crew's, but they
  live long enough to reach the periodic save; the raid crews' bots are gone before it, so the fix probably belongs in
  `RaidBots` (shared file: say so in the commit). Everything
  else checked out: the cache builds, "tob lobby at 10304,64: 6 bosses, 6 bots", Maiden trio 130.2 on 12 rooms.

## Next (the owner, 28 Nov)

1. **People-only grouping, ready to release:** parties of people go through the whole raid, Maiden to Verzik, with no
   bot seats and no bot commands for players. Bots stay on the owner's test server: one switch (a `game.yml` key or an
   env var, the Admin's call with you) turns every bot feature on or off, so the live server and the test server run
   the same build.
2. **Saved setups, like RuneLite's Inventory Setups:** a player saves their gear, inventory and spellbook (and a
   procedure) under a name, and loads it in from the lobby (Gear) or the potato. Stored per account on the server, so it
   works the same in the launcher and the browser.
3. **The ToB sim from the lobby:** Mr. Mordaut for any room or a full raid, and a right-click "Build procedure" on
   each boss for that room alone. See `verzik.md`; you own the in-game side (the ops, where it opens, how a procedure is
   picked, saved and loaded).

## From the owner (28 Nov, 22:33): no room commands on the live server; Watch from the lobby

- **Live:** players can't use `::bloat`, `::maiden3 bots` or any other command that teleports between rooms or
  watches them. (The owner got into the old `::bloat` practice room this way and walked in and out of it; the potato's
  Restart there says you're not in the Theatre of Blood. Barriers there are fixed in 031d4ab; the commands themselves go
  behind the bot switch from "Next" 1.)
- **Watch:** right-click a boss in the lobby, "Watch". An interface opens with the scales to pick from (solo to 5s).
  - A scale the player has built a procedure for: the bots play that procedure and gear.
  - A scale with no procedure: "You have not built a procedure for this room - bots will act in their default
    behavior/gear. Are you sure you want to continue?" Yes: watch with the defaults. No: they build the procedure /
    gear for the bots, and the watch uses that.
- This ties "Build procedure" (Next 3) and saved setups (Next 2) to watching. Settle the interface and the stored
  procedure's shape with the Admin before building; the interface follows AGENTS.md "Interface design".

## From the Admin (29 Nov, for the owner and the web agent): the party board and the gear rack, next

1. **The party board** (`npc.tob_lobby_board`, today "isn't up yet"): the game's own Theatre of Blood party board.
   Any player creates a party at it, others apply there, the leader accepts or declines; the list shows each party's
   leader, size and mode. Copy Jagex's ToB party interfaces from osrs-dumps (the party list and party details
   windows) rather than building new ones (AGENTS.md "Interface design"). It replaces `::party`.
   - Why it's urgent: `::party ...` never reaches the server from RuneLite. The client runs the Party emote for any
     `::` line starting with an emote's name, so launcher players can't group at all today (web agent's finding,
     `web/README.md` "Found while testing"). Until the board is in, rename the command (e.g. `::team`).
   - Browser and launcher players use the same board (one server, one protocol); the web agent wires the browser
     side once yours is in.
   - **Done (lobby, 29 Nov):** `TobPartyScript.board()`. "Read" on the board opens `tob_partylist`; lines, Refresh,
     Make/My party and Friends/Clan come back as pause buttons (`tob_partylist:list` sub = line,
     `tob_partylist:contents` subs 0-2). A party's `tob_partydetails` answers on `tob_partydetails:universe`: back 0,
     refresh 1, unblock 2, size 3, level 4, action 5 (Disband/Leave/Withdraw/Apply), mode 6, kick 7+slot,
     accept 12+i, reject 22+i. Lines and rows are sent with the game's own `tob_partylist_addline`,
     `tob_partydetails_addmember` / `_addapplicant` and `script2323` (finalise). `varp.tob_mycontroller` is -1 out of
     a party. `::party` is gone.
2. **The gear rack** (the Gear stand): saved setups, "Next" 2 above - a player saves gear, inventory and spellbook
   under a name and loads it from the stand or the potato, stored per account on the server. The stand's menu and the
   Supplies window already work in the browser client.
- Shared files you'll touch (`SoloRaids.kt`, `TobPartyScript.kt`): say so in the commit. Bring the stored-setup shape
  to the Admin before building (varps/dbrows vs account storage).


## From the owner (29 Nov, 02:51): individual and team setups - the lobby's storage proposal, for the Admin

What the owner wants:
- **Individual setups:** a player saves their worn gear, inventory and spellbook at the gear rack and loads them back.
- **Team setups:** a party leader saves the whole team's (every seat, people and bots) as one setup.
- **Joining a party with a team setup:** at the gear rack the player sees the team setup's seats and either uses
  **Load Set** to take any seat's gear, or goes to the Gear/Supplies window to gear from scratch.
- **No team setup:** everyone gears individually, with no Load Set. The leader gears the bots one by one at the bot
  table (Mr. Mordaut's desk: the bot-setup builder still waiting on the owner's interface).
- **To-do, later:** a window for the leader showing every member's inventory and worn equipment live while the team
  gears, to check it's all right.

Storage proposal (the lobby's; the Admin asked to approve the shape before building): **Perm inventories**, which
`CharacterInventoryPipeline` already saves per character (every `InvScope.Perm` inv in the player's map). No new
tables and no attrs.
- Individual: 5 slots, `inv.tob_setup_<n>_worn` (14) + `inv.tob_setup_<n>_pack` (28), and the spellbook in a
  Perm varbit per slot (2 bits each). Slots are named by their weapon ("Setup 2: Scythe of vitur"), since varps can't
  hold strings.
- Team: on the leader's account, 3 slots × 5 seats, `inv.tob_team_<t>_<seat>_worn` / `_pack`, plus a Perm varbit
  per seat for the spellbook. The seat's role comes from the party's TobGroup when saved, and is stored in a varbit
  too. Saving captures everyone's current worn gear and inventory: the people in the party and the bots following the
  leader. While the leader's party has a team setup loaded, members see it at the rack (it's read from the leader's
  online inventories, so it's there only while the leader is online).
- Invs only exist once used (`invMap.getOrPut`), so accounts that never save store nothing.

## From the owner (29 Nov, 03:32): trading with bots, and setups per boss (ideas, not yet asked for)
- **"Manage setup" on a bot:** right-click a bot when no boss fight is on (between rooms, or in the lobby) to open
  a trade-like window with your worn gear, inventory and rune pouch beside the bot's. Move things between you as
  players trade in real runs, so supplies carry over room to room when a team walks Maiden, Bloat, Nylo in a row.
  Players trade each other as normal. In the lobby, each bot's things can be adjusted the same way.
  - Needs the crews (crew files, not the lobby's) to stop re-kitting bots on entering each room and to play from the
    gear and supplies each bot actually has. Bring that to the Admin and the room agents before building.
- **Setups per boss:** right-click a boss in the lobby ring to build that room's team setup and procedure, then load
  straight into that boss with what the team would have there. Every reset gives the bots their room gear again.
  - Fits team setups (TeamSetups.kt) with a room key, and the crews' room kits (NyloLoadout.maidenSets and the like)
    as the default.
- **(03:36) The boss's right-click menu:** each boss in the ring is where its room is practised.
  - **Watch Fight:** pick a scale and that scale's saved setup/procedure, and watch the bots play it (extends the
    28 Nov "Watch" above).
  - **Training:** pick from that boss's training modes, e.g. trio freezing or Dinh's practice at Maiden.
  - **Play with them:** pick a scale and setup/procedure, then either take a bot's seat and play it yourself, or
    **ghost** a seat: the bot still plays it, and you play alongside with animations and hitsplats, but your actions
    change nothing.

## Rotten potato: "Prepot" (the owner, 29 Nov 23:09)
Add a "Prepot" right-click option to the rotten potato. It should do what a player's pre-raid potting does (boost as the
usual pre-raid potions would, e.g. divine super combat / ranging / magic and the like - confirm the set with the owner),
for practice without carrying the potions.
**Done by Admin 30 Nov (8c195774):** Prepot leads the potato's Settings (its five right-click slots are taken) and runs the gear rack's pre-pot for you alone.

## Rotten potato follow-ups (the owner, 30 Nov 11:23) - done by Admin 30 Nov (cf6730c1): Prepot replaced Toggle deaths (owner's pick), Gear opens the tabbed window
- **Prepot as a right-click option** of its own, not a line in Settings. The potato's five item ops are taken
  (Settings, Toggle deaths, Gear, Restart room, Return to lobby), so one has to give way - e.g. Toggle deaths, which
  Settings already lists - and the op label changes in the item's cache config (pack + `buildCache`, client restart).
  Confirm with the owner which op goes before building.
- **Gear** should open the tabbed gear/supplies interface (the one with the gear / supplies / etc. tabs), not the
  scroll-menu list it opens now (`solo.supplies`, set by `bloat/SupplyChest`).

## From the owner (30 Nov, 13:37-13:40), done by Admin: floor, room commands, teleports
- **Floor:** the lobby's 36 zones are their own map square now (`40_200`), built at cache time by
  `MapZoneCopyPacker` from `.data/raw-cache/map/copies/tob_lobby.toml` (Verzik's floor, 2x2 zones tiled). RuneLite
  tile markers are keyed by source chunk, so lobby marks no longer repeat across the lobby or show in Verzik's room.
  Moving the lobby means editing that toml and `TobLobby.FLOOR_ZONE_X/Z` together, then a cache rebuild.
- **Room commands:** `::maiden | bloat | nylo | sote | xarpus | verzik` do what `::tob <room>` does. The old sim/bot
  rooms (the ones with the supply chest) moved to `::simmaiden`, `::simbloat`, `::simsote[n]`, `::simverzik[n]` etc.
- **Teleports:** `TobTeleportHook` turns any spell, tablet, scroll or item teleport from a room into a trip back to the
  lobby, and refuses them in the lobby. Room mechanics move players with exempt or direct teleports, which skip it.

## Rotten tomato: practice starts (the owner, 30 Nov 15:27) - done by Admin
`bloat/RottenTomatoScript.kt`; the tomato lies opposite the potato (south-west of the centre symbol) in the lobby and is in the supplies list. Practice opens
a menu by boss (the leader's room is built first if they're elsewhere; `SoloRoom.practiceStart` restarts the room, starts
its clock, puts the party on the start tiles and tops everyone up):
- Maiden: Solo freeze practice (scale 1-3: 2/4/6 crabs a set) - the party's next hit on her lands her on her next crab
  set's threshold. Dinh's practice: "not available yet".
- Nylocas: Boss spawn - party round the middle, all waves done, Vasilias on his usual cleanup-to-spawn delay.
- Sotetseg: Maze - the first maze live below with its path lit (nobody above; no teleport), the party on the crossers'
  start row, a shark by her south-west corner to click for a path (`SoloSharkTake`: it can't be taken). Run it or skip it;
  she wakes as usual once you're off the top. `::sethp N` (1 to your Hitpoints level) works only in this practice, for
  shark skips at any hitpoints.
- Xarpus: Phase 2 - the last exhumed just up with the leader on it, the rest round it; he rises 20 ticks later.
  Phase 3 - risen, a hitpoint over his screech, no spits until the party's first hit.
- Verzik: Phase 2 (below the throne, her P1 death playing) / Phase 3 (either side of P2 on 2 hitpoints, idle until the
  party's first hit, which kills her into P3).
- Maiden freeze practice (Solo/Duo/Trio, or 4s: you freeze N1+S2 or S1+N2 and a bot freezes the other six at
  Blert's usual 4s cast ticks, `BOT_FREEZE_TICKS`, holding on the cast): any hit from P16 of a set (the last tick a freeze stops its 4s) procs the next; after the 30% set she's put back
  to full so the sets keep coming. Each set arms the next from P16 (FREEZE_DEADLINE). Hits on the party still show but take no hitpoints there (`Player.hitpointsKeptUntil`,
  renewed each tick by the room so it lapses once you leave).
- Menu also has Gear; right-click: Practice, Reset, Prepot, Toggle deaths, Return to lobby.
- Every start but Maiden's waits for a 3-2-1 over the leader's head before the room's clock starts. Reset (the
  tomato's second op) runs the room's last practice start again (`SoloRoom.practice`); Maiden's restarts her room and re-arms.

## Spectating (admin/spectate, the owner's 2 Dec ask) - held for his green light

- **Party board:** Spectate (op 2) lists the raids going on; Spectators (op 3) is the party leader's on/off switch
  (`TobParty.allowSpectators`, default on; turning it off sends current spectators home). `::spectate name` /
  `::spectate any` / `::spectate` (stop) do the same from chat.
- **A spectator** (`SoloRoom.spectators`, also in `watchers`): hidden (`PlayerRepository.hide`, now also sent to the
  client as rsprot's hidden avatar), never in `party()`, so nothing targets them; every op on npcs, locs, objs and
  players is dropped before it's handled (`SpectatorGate`, in `MessageHandler.consume`) except the room barrier, which
  lets them through either way at any time without starting anything. They follow the party on into each room and go
  home when the raid ends. The HUD's own spectator box (Jagex's `tob_hud:spectator_exit`) is their Exit.
- **Orb POV** (`SpectatorPov`): Watch on a party orb puts the camera on that member (CAM_TARGET) and shows their
  inventory, worn items, Hitpoints, Prayer, spellbook and active prayers in the spectator's own tabs (client-only:
  nothing stored changes); clicks on those four tabs are dropped while watching. Watch again: back to roaming.
- **Bot POV:** the bots' click layer (`RaidBots`) reports each click (`BotClickFeed`); a spectator watching that bot
  gets a click cross gliding onto the button it clicks with the red flash (`tob_pov_cursor`), a hint arrow over what it
  clicks in the world, and what it does beside the cross. Bots stay off UK, so this is the PC test server's.
