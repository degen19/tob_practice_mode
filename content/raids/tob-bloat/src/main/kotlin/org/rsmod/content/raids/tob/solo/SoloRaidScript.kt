package org.rsmod.content.raids.tob.solo

import com.github.michaelbull.logging.InlineLogger
import dev.openrune.rscm.RSCM
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import jakarta.inject.Inject
import org.rsmod.api.game.process.GameLifecycle
import org.rsmod.api.instances.DEFAULT_EMPTY_INSTANCE_RECLAIM_TICKS
import org.rsmod.api.instances.DEFAULT_INSTANCE_GRACE_TICKS
import org.rsmod.api.instances.InstanceAccess
import org.rsmod.api.instances.InstanceArea
import org.rsmod.api.instances.InstanceSpec
import org.rsmod.api.instances.RegionLocal
import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.api.player.hook.TeleportType
import org.rsmod.api.player.output.mes
import org.rsmod.content.raids.tob.commands.BLOAT_SETTING_ARGS
import dev.or2.central.account.Rights
import org.rsmod.content.raids.tob.commands.TobWhitelist
import org.rsmod.content.raids.tob.commands.bloatSettings
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.protect.ProtectedAccessLauncher
import org.rsmod.api.player.protect.forcedWalk
import org.rsmod.api.player.stat.baseHitpointsLvl
import org.rsmod.api.player.stat.basePrayerLvl
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.player.stat.prayerLvl
import org.rsmod.api.repo.region.RegionTemplate
import org.rsmod.api.script.onAiTimer
import org.rsmod.api.script.onApNpc1
import org.rsmod.api.script.onCommand
import org.rsmod.api.script.onEvent
import org.rsmod.api.script.onIfOverlayButton
import org.rsmod.api.script.onOpLoc1
import org.rsmod.api.script.onOpLoc2
import org.rsmod.api.script.onOpNpc1
import org.rsmod.api.script.onOpNpc2
import org.rsmod.api.script.onOpNpc3
import org.rsmod.api.script.onPlayerLogin
import org.rsmod.api.script.onPlayerLogout
import org.rsmod.game.cheat.Cheat
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.movement.MoveSpeed
import org.rsmod.map.CoordGrid
import org.rsmod.map.util.Bounds
import org.rsmod.plugin.module.PluginModule
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

class SoloRaidModule : PluginModule() {
    override fun bind() {
        addSetBinding<org.rsmod.api.npc.hit.NpcHitLandHook>(SoloLand::class.java)
        addSetBinding<org.rsmod.api.player.hook.PlayerGroundItemDropHook>(LobbyDrops::class.java)
        addSetBinding<org.rsmod.api.npc.hit.NpcHitQueueHook>(PartyHits::class.java)
        addSetBinding<org.rsmod.api.npc.hit.NpcSplashHook>(SoloSplash::class.java)
        addSetBinding<org.rsmod.api.npc.hit.NpcHitpointsFloorHook>(SoloFloor::class.java)
        addSetBinding<org.rsmod.api.death.PlayerDeathOverrideHook>(SoloDeath::class.java)
        addSetBinding<org.rsmod.api.death.NpcAttackValidateHook>(SoloAttackable::class.java)
        addSetBinding<org.rsmod.api.player.hook.PlayerTeleportValidateHook>(TobTeleportHook::class.java)
        addSetBinding<org.rsmod.api.player.hook.PlayerObjTakeValidateHook>(SoloSharkTake::class.java)
        addSetBinding<org.rsmod.api.death.PvPAttackValidateHook>(TobNoPvp::class.java)
        addSetBinding<org.rsmod.api.npc.hit.NpcHitLandHook>(PracticeInfiniteHp::class.java)
        addSetBinding<org.rsmod.api.death.PlayerDeathOverrideHook>(PracticeNoDeath::class.java)
        addSetBinding<org.rsmod.api.death.PlayerDeathOverrideHook>(LobbyDeath::class.java)
    }
}

/**
 * `::tob <room>` - the Theatre of Blood played solo, room by room, as in the game: you come in at the room's barrier
 * (a vyrewatch beside you takes you back to the lobby), Pass starts the room, and once its boss is dead you walk on out to
 * the next room. `::tob stop` returns to the lobby.
 */
private var Player.pvpTutorial by org.rsmod.api.player.vars.intVarp("varp.pvptut_active_tutorial")

class SoloRaidScript
@Inject
constructor(
    private val raids: SoloRaids,
    private val d: SoloDeps,
    private val protectedAccess: ProtectedAccessLauncher,
    private val config: org.rsmod.api.server.config.ServerConfig,
) : PluginScript() {
    private val logger = InlineLogger()

    private val stallWatchers = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Player, Boolean>())

    override fun ScriptContext.startup() {
        TobBotsSwitch.enabled = config.gameplay.tobBots
        // NPC Contact and the commorb (the other Lunar stalls hold everywhere) hold a walk-here path only while a long
        // queue is pending (Preserve turned on, even flicked, queues one for 25 ticks: the owner's clip, 12/14), and
        // always at Bloat
        org.rsmod.game.entity.StallRules.holdIn { p ->
            org.rsmod.game.queue.QueueCategory.LongDiscard in p.queueList || org.rsmod.game.queue.QueueCategory.LongAccelerate in p.queueList ||
                raids.byOwner.values.any { it is BloatSolo && it.contains(p.coords) }
        }
        org.rsmod.game.entity.StallRules.holdFromCastIn { p -> raids.byOwner.values.any { it is BloatSolo && it.contains(p.coords) } }
        org.rsmod.game.entity.ThrallRules.blockWhen { thrall, target ->
            val room = raids.byOwner.values.firstOrNull { it.contains(target.coords) && it.inArena(it.real(target.coords)) }
            room != null && !(room.contains(thrall) && room.inArena(room.real(thrall)))
        }
        org.rsmod.game.entity.StallRules.onStall { p, locked -> raids.byOwner.values.firstOrNull { it is BloatSolo && it.contains(p.coords) }?.let { (it as BloatSolo).stalled(p, locked) } }
        // Hide/Show on the nylocas counter and the instance timer is the client's own (tob_nylo_count_toggle); nothing to do here
        onIfOverlayButton("component.tob_nylo_count:box") {}
        onIfOverlayButton(InstanceTimer.BOX) {}
        onIfOverlayButton(TobPing.BUTTON) { event ->
            val tick = d.mapClock.cycle
            if (event.op == dev.openrune.types.aconverted.interf.IfButtonOp.Op1) return@onIfOverlayButton TobPing.x(player, event.comsub, tick)
            if (event.op != dev.openrune.types.aconverted.interf.IfButtonOp.Op2) return@onIfOverlayButton
            val tile = TobPing.tile(player, event.comsub, tick) ?: return@onIfOverlayButton
            roomOf(player)?.ping(player, tile)
        }
        raids.travel = { p, r, a -> travel(p, r, a) }
        raids.returnToLobby = { a -> returnToLobby(a.player, a) }
        raids.startGroup = { leader, group, room, access -> startGroup(leader, group, room, access) }
        raids.closeRoom = { room -> close(room) }
        raids.passage = { access, at -> access.passage(at) }
        SoloBarrier.partyOf = { p -> raids.partyOf?.invoke(p) }
        if (System.getenv("TOB_NODEATH") != null) org.rsmod.api.player.PracticeSettings.forceNoDeaths = true
        org.rsmod.api.player.PracticeSettings.prayerHeld = { p -> raids.around(p)?.holdsPrayer(p) == true }
        onEvent<GameLifecycle.LateCycle> {
            for (room in raids.byOwner.values) {
                room.sendThrownHits()
                room.sendVengeance()
            }
        }
        // the dead watching their party fight on are as untouchable as spectators
        org.rsmod.api.player.SpectatorGate.spectating = { p -> raids.spectating(p) != null || raids.byOwner.values.any { p in it.fallen } }
        val barrierId = BARRIER.asRSCM(RSCMType.LOC)
        org.rsmod.api.player.SpectatorGate.locAllowed = { _, id -> id == barrierId }
        val ownTabs = POV_BLOCKED_TABS.map { it.asRSCM(RSCMType.INTERFACE) }.toSet()
        org.rsmod.api.player.SpectatorGate.ifAllowed = { p, id -> SpectatorPov.watching(p) == null || id !in ownTabs }
        for ((i, orb) in TobHud.ORB_BUTTONS.withIndex()) {
            onIfOverlayButton(orb) {
                val room = raids.spectating(player) ?: return@onIfOverlayButton
                val member = (listOf(room.owner) + room.helpers).getOrNull(i) ?: return@onIfOverlayButton
                if (SpectatorPov.watching(player) === member) {
                    SpectatorPov.stop(player)
                    mes("You look around on your own again.")
                } else {
                    SpectatorPov.start(player, member)
                }
            }
        }
        onIfOverlayButton(TobHud.SPECTATOR_EXIT) { raids.sendSpectatorHome?.invoke(player, "You stop spectating.") }
        onCommand("spectate") {
            desc = "Spectate a player's raid unseen - ::spectate name, ::spectate any (no name: stop)"
            cheat {
                val name = args.joinToString(" ").trim()
                if (name.isEmpty()) return@cheat raids.sendSpectatorHome?.invoke(player, "You stop spectating.") ?: Unit
                val room = raids.byOwner.values.firstOrNull { name.equals("any", true) && it.owner !== player || it.owner.username.equals(name, true) || it.owner.displayName.equals(name, true) || it.helpers.any { h -> h.displayName.equals(name, true) } }
                    ?: return@cheat player.mes("$name isn't raiding.")
                spectate(player, room, null)?.let { player.mes(it) }
            }
        }
        raids.spectate = { p, room, a -> spectate(p, room, a) }
        raids.sendSpectatorHome = { p, why -> raids.spectating(p)?.let { room -> sendSpectatorHome(p, room, why) } }
        onPlayerLogout { raids.spectating(player)?.let { dropSpectator(player, it) } }
        onEvent<GameLifecycle.StartCycle> {
            for (room in raids.byOwner.values) room.noteSpecialEnergy()
            for (p in raids.teleportedOut.toList()) if (p.isSlotAssigned) returnToLobby(p)
            raids.teleportedOut.clear()
            tickRooms()
        }
        onAiTimer("npc.verzik_phase3") { (raids.forNpc(npc) as? VerzikSolo)?.afterInput(npc) }
        onEvent<GameLifecycle.LateCycle> {
            for (room in raids.byOwner.values.toList()) runCatching { room.lateTick() }.onFailure { e -> logger.error(e) { "tob room late tick" } }
            SoloBarrier.settle()
            for (p in stallWatchers) if (p.isSlotAssigned) p.mes("stall c=${d.mapClock.cycle} seq=${p.pendingSequence.id} delayed=${p.isDelayed}")
        }
        SoloBarrier.collision = d.collision
        // ToB practice is at the game's own experience rates: no boosted XP
        onPlayerLogin {
            player.xpRate = 1.0
            player.globalXpRate = 1.0
            // the client's var reset leaves this at 0, a real dbrow, and inside any instance its spellbook then counts
            // only the PvP tutorial's fake runes: no spell lights up in the Theatre
            player.pvpTutorial = -1
        }
        onCommand("tob") {
            desc = "Theatre of Blood, solo: ::tob maiden | bloat | nylo | sote | xarpus | verzik | stop"
            invalidArgs = "Usage: ::tob <room> | stop"
            cheat { if (!TobBotsSwitch.refuse(player)) tob() }
        }
        onCommand("sethp") {
            desc = "Sotetseg Maze practice only: set your hitpoints for practising shark skips - ::sethp 40"
            requiredRights = null
            invalidArgs = "Usage: ::sethp <hitpoints>, e.g. ::sethp 40"
            cheat {
                val room = raids.byOwner.values.firstOrNull { it.contains(player.coords) && (it as? SoteSolo)?.mazePractice == true }
                    ?: return@cheat player.mes("::sethp only works in the tomato's Sotetseg Maze practice.")
                val hp = args[0].toInt().coerceIn(1, player.baseHitpointsLvl)
                player.statMap.setCurrentLevel("stat.hitpoints", hp.toByte())
                player.mes("Hitpoints set to $hp.")
                logger.info { "sote maze practice: ${player.username} set hitpoints to $hp in ${room.owner.username}'s room" }
            }
        }
        onCommand("stalldebug") {
            desc = "Each tick, whether you're delayed (locked) next tick - for timing stalls"
            cheat { if (!stallWatchers.remove(player)) stallWatchers += player }
        }
        onCommand("stalltarget") {
            desc = "A sturdy man beside you to hit while timing stalls"
            cheat {
                val npc = org.rsmod.game.entity.Npc("npc.man", player.coords.translate(1, 0))
                d.npcRepo.add(npc, 2000)
                npc.baseHitpointsLvl = 5000
                npc.hitpoints = 5000
                npc.mode = dev.openrune.types.NpcMode.None
                player.mes("stalltarget slot=${npc.slotId}")
            }
        }
        onCommand("gamevalid") {
            desc = "A gameval's id (a component's packed) - ::gamevalid component.magic_spellbook:spellbook_swap"
            cheat {
                val type = if (args[0].startsWith("component.")) RSCMType.COMPONENT else RSCMType.OBJ
                player.mes("gamevalid ${args[0]}=${args[0].asRSCM(type)}")
            }
        }
        onCommand("setprayer") {
            desc = "Set your prayer points (no number: show them) - ::setprayer 0"
            cheat {
                args.getOrNull(0)?.toIntOrNull()?.let { player.statMap.setCurrentLevel("stat.prayer", it.coerceIn(0, 255).toByte()) }
                player.mes("Prayer: ${player.prayerLvl}/${player.basePrayerLvl}")
            }
        }
        for (name in ROOM_COMMANDS) {
            onCommand(name) {
                desc = if (name == "bloat") "Theatre of Blood, solo: ::bloat (same as ::tob bloat); whitelist: ::bloat turn X / down X / details" else "Theatre of Blood, solo: ::$name (same as ::tob $name)"
                // the whitelist's ::bloat turn/down/details share the room command, so it lets them in and checks the rest itself
                if (name == "bloat") {
                    requiredRights = null
                    visibleTo = { it.modLevel.isAtLeast(Rights.ADMINISTRATOR) || TobWhitelist.contains(it) }
                }
                cheat {
                    if (name == "bloat" && args.getOrNull(0)?.lowercase() in BLOAT_SETTING_ARGS) return@cheat bloatSettings(player, args)
                    if (name == "bloat" && !player.modLevel.isAtLeast(Rights.ADMINISTRATOR)) return@cheat player.mes("Usage: ::bloat turn X, ::bloat down X (1-63, 0 to clear) or ::bloat details")
                    if (name == "bloat" && args.getOrNull(0)?.lowercase() in BLOAT_PROCEDURE_ARGS) bloatProcedures()
                    else if (!TobBotsSwitch.refuse(player)) copy(args = listOf(name)).tob()
                }
            }
        }
        for (type in QUEUE_WATCHED) {
            onEvent<org.rsmod.api.npc.events.NpcHitEvents.Modify>(type.asRSCM(RSCMType.NPC).toLong()) { raids.forNpc(npc)?.queued(npc, hit) }
        }
        for (loc in ROOM_LOCS) onOpLoc1(loc) { roomLoc(loc, it.loc.coords, 1) }
        onOpLoc1(BARRIER) { barrier(it.loc) }
        onOpLoc1(PASSAGE) { passage(it.loc.coords) }
        onOpLoc2(PASSAGE) { passage(it.loc.coords) }
        onOpNpc1(VYREWATCH) {
            startDialogue(it.npc) {
                chatNpc(neutral, "Done in here? I can take you back to the lobby.")
                if (choice2("Take me back to the lobby.", true, "Not yet.", false)) returnToLobby(player, access)
            }
        }
        onOpNpc2(VYREWATCH) { returnToLobby(player, this) }
        // Talk-to from where you stand once she's in range (10 tiles), not walked up to her (the main game)
        // her seated self is a multi-npc: a click comes in as whichever form the client shows, so each form is bound
        for (seated in VERZIK_SEATED) {
            onApNpc1(seated) { (raids.around(player) as? VerzikSolo)?.begin(this) }
            onOpNpc2(seated) { returnToLobby(player, this) }
            onOpNpc3(seated) { (raids.around(player) as? VerzikSolo)?.begin(this) }
        }
        onOpLoc1(VERZIK_TREASURE_ENTRY) { returnToLobby(player, this) }
        onOpLoc2(VERZIK_TREASURE_ENTRY) { returnToLobby(player, this) }
    }

    /** `::bloat save <procedure> <role>`: your part of your last Bloat room, saved as a role bots can play; `::bloat procedures` lists them. */
    private fun Cheat.bloatProcedures() {
        if (args[0].lowercase() == "procedures") {
            val all = BloatProcedures.list()
            if (all.isEmpty()) player.mes("No saved Bloat procedures yet: ::bloat save <procedure> <role>") else all.forEach(player::mes)
            return
        }
        val procedure = args.getOrNull(1)?.lowercase()
        val role = args.getOrNull(2)?.lowercase()
        if (procedure == null || role == null || !BloatProcedures.validName(procedure) || !BloatProcedures.validName(role)) {
            return player.mes("::bloat save <procedure> <role> (up to 24 letters, digits, - or _)")
        }
        val recording =
            (raids.forPlayer(player) as? BloatSolo)?.recordingText()?.takeIf { it.isNotEmpty() }
                ?: BloatProcedures.latestRecording(player.username)
                ?: return player.mes("No Bloat room recorded for you yet.")
        player.mes(BloatProcedures.save(player.username, recording, procedure, role))
    }

    private suspend fun ProtectedAccess.barrier(loc: org.rsmod.game.loc.BoundLocInfo) {
        raids.around(player)?.let { return SoloBarrier.pass(this, it, loc.bounds()) }
        raids.practiceBarrier?.let { return it(this, loc) }
        player.mes("Nothing interesting happens.")
    }

    private fun Cheat.tob() {
        val arg = args.getOrNull(0)?.lowercase() ?: return player.mes("::tob maiden | bloat | nylo | sote | xarpus | verzik | stop")
        when (arg) {
            "stop" -> returnToLobby(player)
            "where" -> {
                val room = raids.byOwner[player.username] ?: return player.mes("You're not in the Theatre.")
                val r = room.real(player.coords)
                player.mes("${room.id.label}: you're on ${r.x}, ${r.z} (level ${r.level}); room tick ${room.t}.")
            }
            "map" -> raids.byOwner[player.username]?.let { dumpMap(it) }
            "mode" -> raids.switchMode(player)
            "start" -> raids.byOwner[player.username]?.start()
            "auto" -> raids.bots?.toggleAuto(player) ?: player.mes("There's no autopilot on this world.")
            "hp" -> raids.byOwner[player.username]?.autoTarget()?.let { it.hitpoints = args.getOrNull(1)?.toIntOrNull() ?: it.hitpoints }
            else -> {
                val room = TobRoom.parse(arg) ?: return player.mes("::tob maiden | bloat | nylo | sote | xarpus | verzik | stop")
                travel(player, room)
            }
        }
    }

    /** Leaves the room you're in (or stops watching a bot team) for the lobby; from inside a script ([access]) the jump is made there. */
    private fun returnToLobby(player: Player, access: ProtectedAccess? = null) {
        val dest = raids.lobby?.invoke() ?: EXIT
        raids.spectating(player)?.let { watched ->
            dropSpectator(player, watched)
            if (access != null) access.telejump(dest, TeleportType.Exempt) else protectedAccess.launch(player) { telejump(dest, TeleportType.Exempt) }
            return player.mes("You stop spectating and return to the lobby.")
        }
        if (raids.bots?.leave(player) != true) {
            val owned = raids.byOwner[player.username]
            val joined = owned ?: raids.byOwner.values.firstOrNull { player in it.helpers } ?: return player.mes("You're not in the Theatre.")
            if (owned != null) {
                for (p in owned.helpers.toList()) if (p.isSlotAssigned && owned.contains(p.coords)) leaveRoom(p, owned, "${player.displayName} left the Theatre, so your party returns to the lobby.")
                close(owned)
            } else {
                joined.helpers -= player
            }
            org.rsmod.api.player.SurgeCooldown.clear(player)
            TobHud.close(player, d.eventBus)
            player.npcViewDistance = null
            player.playerViewDistance = null
        }
        if (access != null) access.telejump(dest, TeleportType.Exempt) else protectedAccess.launch(player) { telejump(dest, TeleportType.Exempt) }
        player.mes("You return to the lobby.")
    }

    /**
     * Takes [player] to the corridor outside [room]'s barrier (a fresh copy of the room). From inside a script
     * ([access]) the jump is made there; otherwise it's launched.
     */
    fun travel(player: Player, room: TobRoom, access: ProtectedAccess? = null) {
        if (raids.spectating(player) != null) return player.mes("You're spectating: stop first (::spectate, or the potato's Return to lobby).")
        val party = raids.partyOf?.invoke(player)
        if (party != null && party.first() !== player) return followLeader(player, party.first(), room, access)
        // a leader with their geared-up bots behind them takes the whole team in, each bot in its seat
        val team = raids.teamOf?.invoke(player)
        if (team != null && team.bots.isNotEmpty() && raids.followers[player.username].orEmpty().any { it.isSlotAssigned }) {
            raids.startGroup?.invoke(player, team, room, access)?.let { player.mes(it) }
            return
        }
        // into the raid at its start: no surge cooldown carried in
        if (room == TobRoom.MAIDEN) org.rsmod.api.player.SurgeCooldown.clear(player)
        val old = raids.byOwner[player.username]
        val following = old?.let { o -> party.orEmpty().filter { it !== player && it.isSlotAssigned && o.contains(it.coords) } }.orEmpty()
        val spectating = old?.spectators?.filter { it.isSlotAssigned }.orEmpty()
        old?.let { o -> for (s in spectating) dropSpectator(s, o) }
        old?.let { close(it) }
        val area =
            if (room.allLevels) {
                val zx = (room.regions.minOf { it ushr 8 }) shl 3
                val zz = (room.regions.minOf { it and 0xFF }) shl 3
                val w = (room.regions.maxOf { it ushr 8 } - room.regions.minOf { it ushr 8 } + 1) * 8
                val h = (room.regions.maxOf { it and 0xFF } - room.regions.minOf { it and 0xFF } + 1) * 8
                val template =
                    RegionTemplate.createLarge {
                        copyAllLevels(zx, zz) {
                            zoneWidth = w
                            zoneLength = h
                            regionZoneX = 0
                            regionZoneZ = 0
                        }
                    }
                InstanceArea.template(template, RegionLocal(0, 0, 0, 0, 0), EXIT)
            } else {
                InstanceArea.copyRegions(regionIds = room.regions)
            }
        val session =
            d.instances.createServerOwned(
                key = "tob_solo_${room.name.lowercase()}",
                spec =
                    InstanceSpec(
                        fee = 0,
                        maxPlayers = 5,
                        reclaimTicks = DEFAULT_EMPTY_INSTANCE_RECLAIM_TICKS,
                        graceTicks = DEFAULT_INSTANCE_GRACE_TICKS,
                        area = area,
                        settingsRowId = -1,
                    ),
                access = InstanceAccess.Private,
                currentTick = d.mapClock.cycle,
            ) ?: return player.mes("No instance space free; try again shortly.")
        val region = checkNotNull(d.instances.regionOf(session))
        val origin = CoordGrid((room.regions.minOf { it ushr 8 }) * 64, (room.regions.minOf { it and 0xFF }) * 64, 0)
        val copyBase = CoordGrid(region.southWest.x, region.southWest.z, 0)
        val solo =
            when (room) {
                TobRoom.MAIDEN -> MaidenSolo(player, session, d, origin, copyBase)
                TobRoom.BLOAT -> BloatSolo(player, session, d, origin, copyBase)
                TobRoom.NYLOCAS -> NyloSolo(player, session, d, origin, copyBase)
                TobRoom.SOTETSEG -> SoteSolo(player, session, d, origin, copyBase)
                TobRoom.XARPUS -> XarpusSolo(player, session, d, origin, copyBase)
                TobRoom.VERZIK -> VerzikSolo(player, session, d, origin, copyBase)
            }
        raids.byOwner[player.username] = solo
        solo.anchor = raids.lineTicks.remove(player.username) ?: solo.builtAt
        logger.info { "tob $room: instance cycle from clock ${solo.anchor} (built ${solo.builtAt})" }
        solo.build()
        if (System.getenv("TOB_MAPDUMP") != null) dumpMap(solo)
        if (room != TobRoom.VERZIK) {
            val guard = Npc(VYREWATCH, solo.at(solo.chest.first))
            d.npcRepo.add(guard, Int.MAX_VALUE)
            guard.respawns = false
            d.instances.attachNpc(session.id, guard)
        }
        player.npcViewDistance = VIEW_DISTANCE
        player.playerViewDistance = VIEW_DISTANCE
        TobHud.open(player, d.eventBus)
        val dest = solo.at(solo.entry)
        if (access != null) access.telejump(dest, TeleportType.Exempt) else protectedAccess.launch(player) { telejump(dest, TeleportType.Exempt) }
        val back = if (room == TobRoom.VERZIK) "Verzik's throne" else "the vyrewatch"
        player.mes("${room.label}. Pass the barrier when you're ready: the potato's Gear has your supplies, and $back takes you back to the lobby.")
        logger.info { "tob solo: ${player.username} -> $room (instance ${session.id})" }
        for (p in following) joinRoom(p, solo, null)
        for (s in spectating) spectate(s, solo, null)
    }

    /**
     * [player] spectates [room]: unseen and untouchable, at its barrier, free to walk the room (barriers let them through
     * either way); the room's messages and HUD reach them, and they follow the party on into each room. Null once done,
     * else why they can't.
     */
    private fun spectate(player: Player, room: SoloRoom, access: ProtectedAccess?): String? {
        if (!raids.isLive(room)) return "That raid has ended."
        if (player === room.owner || player in room.helpers) return "You're in that raid."
        if (roomOf(player) != null || raids.bots?.busy(player) == true) return "Leave the Theatre first."
        if (raids.bots?.isBot(room.owner) != true && !raids.allowsSpectators(room)) return "That party isn't taking spectators."
        raids.spectating(player)?.let { dropSpectator(player, it) }
        room.spectators += player
        if (player !in room.watchers) room.watchers += player
        d.playerRepo.hide(player)
        player.npcViewDistance = VIEW_DISTANCE
        player.playerViewDistance = VIEW_DISTANCE
        TobHud.open(player, d.eventBus)
        TobHud.spectatorOps(player)
        val dest = room.at(room.entry)
        if (access != null) access.telejump(dest, TeleportType.Exempt) else protectedAccess.launch(player) { telejump(dest, TeleportType.Exempt) }
        player.mes("You're spectating ${room.owner.displayName}'s party at ${room.id.label}: nobody sees you and nothing you do touches the raid. The potato's Return to lobby ends it.")
        return null
    }

    private fun sendSpectatorHome(player: Player, room: SoloRoom, why: String) {
        dropSpectator(player, room)
        if (!player.isSlotAssigned) return
        val dest = raids.lobby?.invoke() ?: EXIT
        protectedAccess.launch(player) { telejump(dest, TeleportType.Exempt) }
        player.mes(why)
    }

    /** [player] stops spectating [room] (they stay where they stand: the caller moves them). */
    private fun dropSpectator(player: Player, room: SoloRoom) {
        SpectatorPov.stop(player)
        room.spectators -= player
        room.watchers -= player
        if (player.isSlotAssigned) {
            d.playerRepo.reveal(player)
            TobHud.close(player, d.eventBus)
            player.npcViewDistance = null
            player.playerViewDistance = null
        }
    }

    /**
     * A party member heads for [room]: their party's leader goes into each room first, and everyone else follows them
     * into the leader's own copy of it (never one of their own, nor a different room).
     */
    private fun followLeader(player: Player, leader: Player, room: TobRoom, access: ProtectedAccess?) {
        val theirs = raids.byOwner[leader.username] ?: return player.mes("${leader.displayName} leads your party, so they go into the Theatre first.")
        if (theirs.id != room) return player.mes("Your party is at ${theirs.id.label}: ${leader.displayName} goes into ${room.label} first.")
        if (player in theirs.helpers && theirs.contains(player.coords)) return
        joinRoom(player, theirs, access)
    }

    /** [player] into [room] beside its owner, outside its barrier. */
    private fun joinRoom(player: Player, room: SoloRoom, access: ProtectedAccess?) {
        for (other in raids.byOwner.values) if (other !== room) other.helpers -= player
        raids.byOwner[player.username]?.let { close(it) }
        if (player !in room.helpers) room.helpers += player
        player.npcViewDistance = VIEW_DISTANCE
        player.playerViewDistance = VIEW_DISTANCE
        TobHud.open(player, d.eventBus)
        val dest = room.at(room.entry)
        if (access != null) access.telejump(dest, TeleportType.Exempt) else protectedAccess.launch(player) { telejump(dest, TeleportType.Exempt) }
        player.mes("${room.id.label}, with ${room.owner.displayName}'s party.")
    }

    /** A party member sent back to the lobby because the room they were in has gone. */
    private fun leaveRoom(player: Player, room: SoloRoom, why: String) {
        room.helpers -= player
        org.rsmod.api.player.SurgeCooldown.clear(player)
        TobHud.close(player, d.eventBus)
        player.npcViewDistance = null
        player.playerViewDistance = null
        val dest = raids.lobby?.invoke() ?: EXIT
        protectedAccess.launch(player) { telejump(dest, TeleportType.Exempt) }
        player.mes(why)
    }

    private fun close(room: SoloRoom) {
        for (s in room.spectators.toList()) sendSpectatorHome(s, room, "The raid you were spectating has ended.")
        raids.byOwner.values.remove(room)
        room.resets++
        room.cleanup()
        d.instances.end(room.session)
    }

    private fun tickRooms() {
        if (raids.byOwner.isEmpty()) return
        for (room in raids.byOwner.values.toList()) {
            try {
                if (!room.owner.isSlotAssigned) {
                    for (p in room.helpers.toList()) if (p.isSlotAssigned && room.contains(p.coords)) leaveRoom(p, room, "Your party's leader logged out, so your party returns to the lobby.")
                    close(room)
                    continue
                }
                room.tick()
                if (room.spectators.isNotEmpty()) {
                    val members = listOf(room.owner) + room.helpers
                    for (s in room.spectators.toList()) SpectatorPov.tick(s, members)
                }
                if (raids.bots?.tick(room) == true) continue
                val p = room.player() ?: continue
                if (room.cleared && room.id.onLine(room.real(p.coords)) && raids.lineTicks.putIfAbsent(p.username, d.mapClock.cycle - 1) == null) {
                    logger.info { "tob ${room.id}: ${p.username} on the exit line at ${room.real(p.coords)}, clock ${d.mapClock.cycle - 1}" }
                }
                val out = room.cleared && room.walkOn && !room.inArena(room.real(p.coords)) && !p.isDelayed
                if (!out) room.outSince = -1 else if (room.outSince < 0) room.outSince = room.t
                // players walk to the Formidable passage; if they haven't found it a while after leaving, take them on
                val viaPassage = raids.bots?.autopiloted(room.owner) != true && room.hasPassage() && room.t - room.outSince < PASSAGE_GRACE
                if (out && !viaPassage) {
                    val next = room.id.next
                    if (next == null) {
                        room.leftAfterClear()
                    } else if (raids.bots?.nextRoom(room.owner)?.also { travel(p, it) } != null) {
                        continue
                    } else {
                        p.mes("You head on to ${next.label}.")
                        travel(p, next)
                    }
                }
            } catch (e: Exception) {
                logger.error(e) { "tob solo: room tick failed (${room.id})" }
            }
        }
    }

    private fun roomOf(player: Player): SoloRoom? = raids.byOwner[player.username] ?: raids.byOwner.values.firstOrNull { player in it.helpers }

    /**
     * The lobby's Start: [leader]'s [group] goes to the corridor outside [where], each person in their seat. A group with
     * bot seats is the bots' to start where a world has them; without, only its people go. Null once it's done, else why
     * it can't be.
     */
    private fun startGroup(leader: Player, group: TobGroup, where: TobRoom, access: ProtectedAccess? = null): String? {
        if (group.bots.isNotEmpty()) raids.bots?.let { return it.startGroup(leader, group, where, access) }
        val people = group.people.map { name -> d.players.firstOrNull { it.username == name } ?: return "$name isn't online." }
        if (people.any { roomOf(it) != null || raids.bots?.busy(it) == true }) return "Someone in the team is already in the Theatre."
        travel(leader, where, access)
        val room = raids.byOwner[leader.username] ?: return "No instance space free; try again shortly."
        for (p in people) {
            if (p === leader) continue
            room.helpers += p
            org.rsmod.game.entity.util.PathingEntityCommon.telejump(p, d.collision, room.at(room.entry))
            p.npcViewDistance = VIEW_DISTANCE
            p.playerViewDistance = VIEW_DISTANCE
            TobHud.open(p, d.eventBus)
            p.mes("${leader.displayName} takes the team to ${where.label}.")
        }
        return null
    }

    /**
     * The Formidable passage past a cleared room: you walk through it onto the room's exit line, the screen goes dark
     * red around the turning portal, and you come out at the next room under its name.
     */
    private suspend fun ProtectedAccess.passage(at: CoordGrid) {
        val room = raids.forPlayer(player) ?: return
        if (!room.cleared) return
        val next = room.id.next ?: return room.leftAfterClear()
        val dx = Integer.signum(at.x - player.coords.x)
        val dz = Integer.signum(at.z - player.coords.z)
        val through =
            if (dx == 0 && dz == 0) PASSAGE_STEPS.map { (x, z) -> at.translate(x, z) }.firstOrNull { room.id.onLine(room.real(it)) }
            else CoordGrid(at.x + dx, at.z + dz, at.level).takeIf { (dx == 0) != (dz == 0) && room.id.onLine(room.real(it)) }
        if (through != null) forcedWalk(through, crossTiles = PASSAGE_CROSS)
        TobHud.portal(player)
        delay(PASSAGE_FADE_TICKS)
        travel(player, next, this)
        delay(1)
        TobHud.arrive(player, next.label)
    }

    private suspend fun ProtectedAccess.roomLoc(loc: String, at: CoordGrid, op: Int) {
        val room = raids.forPlayer(player) ?: return
        room.opLoc(loc, room.real(at), op, this)
    }

    private fun dumpMap(room: SoloRoom) {
        val id = room.id
        for (level in if (id.allLevels) listOf(0, 3) else listOf(id.level)) {
            for (y in id.maxY downTo id.minY) {
                val row = (id.minX..id.maxX).joinToString("") { x -> if (room.blocked(CoordGrid(x, y, level))) "#" else "." }
                if (row.contains('.')) logger.info { "tobmap ${id.name} L$level y=$y x${id.minX} $row" }
            }
        }
    }

    companion object {
        const val VYREWATCH = "npc.tob_lobby_vyrewatch"
        const val VERZIK_TREASURE_ENTRY = "loc.tob_dungeon_verzik_throne_door_opened"
        private val VERZIK_SEATED = listOf("npc.verzik_initial", "npc.verzik_initial_base", "npc.verzik_initial_quickstart")

        /** NPCs and players in a room drawn from this far (3x the game's 15): the whole room, end to end. */
        const val VIEW_DISTANCE = 45
        val BLOAT_PROCEDURE_ARGS = setOf("save", "procedures")
        val ROOM_COMMANDS = listOf("maiden", "bloat", "nylo", "sote", "xarpus", "verzik")

        /** NPCs whose hits are judged when thrown (Vasilias's colour, Xarpus's gaze, a nylocas' damage on its way). */
        val QUEUE_WATCHED =
            listOf(
                "npc.tob_nylocas_incoming_melee", "npc.tob_nylocas_incoming_ranged", "npc.tob_nylocas_incoming_magic",
                "npc.tob_nylocas_big_incoming_melee", "npc.tob_nylocas_big_incoming_ranged", "npc.tob_nylocas_big_incoming_magic",
                "npc.tob_nylocas_fighting_melee", "npc.tob_nylocas_fighting_ranged", "npc.tob_nylocas_fighting_magic",
                "npc.tob_nylocas_big_fighting_melee", "npc.tob_nylocas_big_fighting_ranged", "npc.tob_nylocas_big_fighting_magic",
                "npc.nylocas_boss_spawning", "npc.nylocas_boss_melee", "npc.nylocas_boss_ranged", "npc.nylocas_boss_magic", "npc.tob_xarpus_combat",
                "npc.tob_xarpus_static", "npc.tob_xarpus_feeding", "npc.tob_verzik_phase2_armourednylocas")
        val EXIT = CoordGrid(3676, 3219, 0)
        const val BARRIER = "loc.tob_arena_barrier"

        /** A spectator watching someone has their tabs showing that player's: clicks on them aren't handled. */
        val POV_BLOCKED_TABS = listOf("interface.inventory", "interface.wornitems", "interface.magic_spellbook", "interface.prayerbook")
        const val PASSAGE = "loc.tob_dungeon_walkway_exit_clickbox"
        const val PASSAGE_CROSS = 2
        const val PASSAGE_FADE_TICKS = 2
        private val PASSAGE_STEPS = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
        const val PASSAGE_GRACE = 100
        val ROOM_LOCS =
            listOf(
                "loc.tob_dungeon_xarpus_arena_door_exit",
                "loc.tob_skeleton_with_weapon",
                "loc.tob_sotetseg_darkrealm_exit",
                "loc.tob_dungeon_verzik_entrance_door",
                "loc.tob_dungeon_verzik_throne_empty",
            )
    }
}

/** Pass on a barrier in a solo room (the barrier handler hands over here). */
object SoloBarrier {
    /** Bots, who go in without the "ready to fight?" question. */
    val noAsk = HashSet<Player>()

    /** Set by [SoloRaidScript]: someone just started [SoloRoom] at its barrier (a team's bots go in with them). */
    var onStarted: ((SoloRoom) -> Unit)? = null

    /** Set by [SoloRaidScript]: the people in a player's party (null when they're on their own). */
    var partyOf: ((Player) -> List<Player>?)? = null

    suspend fun pass(access: ProtectedAccess, room: SoloRoom, barrier: Bounds) {
        with(access) {
            val xs = barrier.x until barrier.x + barrier.width
            val zs = barrier.z until barrier.z + barrier.length
            val start = player.coords
            if (start.x !in xs && start.z !in zs) {
                val front = frontOf(start, xs, zs) ?: return
                cross(player, front, 1)
                delay(1)
                if (player.coords != front) return
            }
            val here = room.real(player.coords)
            val inside = room.inArena(here)
            val watching = player in room.watchers
            val spectator = player in room.spectators
            // a cleared room's barrier lets you through either way, as often as you like (the owner); a spectator's always does
            if (spectator) {
                Unit
            } else if (!inside && !room.cleared) {
                if (watching && room.t < 0 && room.passAt != player.currentMapClock) return mes("Your party's leader goes in first.")
                if (room.t < 0 && player !in noAsk && !watching) {
                    val missing = partyOf?.invoke(player).orEmpty().filter { !room.contains(it.coords) }
                    if (missing.isNotEmpty()) return mes("Your whole party has to be here first: ${missing.joinToString { it.displayName }}.")
                    val choice = chatMenu("Is your party ready to fight?", "Yes, let's begin.", "No, don't start yet.")
                    if (choice != 0) return
                }
                // the setup a death hands back is the one you walk in with, whoever started the room (the owner, 12/14:
                // a death in a room someone else had started gave back an older setup)
                if (!watching) SoloRespawn.save(player)
            } else if (!room.cleared) {
                return mes("You can't leave while the fight goes on.")
            }
            val p = player.coords
            val dest =
                when {
                    p.x in xs -> CoordGrid(p.x, if (p.z < zs.first) zs.last + 1 else zs.first - 1, p.level)
                    p.z in zs -> CoordGrid(if (p.x < xs.first) xs.last + 1 else xs.first - 1, p.z, p.level)
                    else -> return
                }
            if (!inside && room.t < 0 && !watching && !spectator) {
                room.start()
                onStarted?.invoke(room)
            }
            // as the game's barrier: you're on the far side from this tick, the walk through drawn over two, and you
            // can't move again until two ticks on, whatever you click (recordings: 640 of 790 crossings; Blert agrees)
            player.clearInteractionRoute()
            teleport(dest, TeleportType.Exempt)
            // bots keep the old hold: their walk-ins are tuned on it to Blert's ticks (the Maiden agent's, 144 of 144)
            delay(if (player in noAsk) BOT_PASS_TICKS else PASS_TICKS)
        }
    }

    /**
     * The tile in front of a barrier for someone standing diagonally off its corner (the room's barriers are rows of
     * one-tile locs, and Pass on the next one along reaches from there): the free one of the two tiles beside them.
     */
    private fun frontOf(p: CoordGrid, xs: IntRange, zs: IntRange): CoordGrid? {
        val flags = collision ?: return null
        return listOf(CoordGrid(p.x.coerceIn(xs), p.z, p.level), CoordGrid(p.x, p.z.coerceIn(zs), p.level))
            .firstOrNull { flags[it.x, it.z, it.level] == 0 }
    }

    /** Players walking through a barrier, and the tile they're walking to. */
    private val crossing = HashMap<Player, Pair<CoordGrid, Int>>()

    /**
     * Walks [player] through the barrier to [dest] (unchecked, the client's own walk). The script lets go as the last
     * step starts, so you're free to click on the tick you arrive; [settle] ends the walk once you're there.
     */
    private suspend fun ProtectedAccess.cross(player: Player, dest: CoordGrid, tiles: Int) {
        player.forcedRoute = true
        player.resetPendingFaceSquare()
        player.routeRequest = null
        player.routeDestination.clear()
        player.routeDestination.add(dest)
        player.moveSpeed = MoveSpeed.Walk
        player.tempMoveSpeed = MoveSpeed.Walk
        crossing[player] = dest to tiles + CROSS_GRACE
        if (tiles > 1) delay(tiles - 1)
    }

    /** After the tick's movement: a crossing that's arrived (or run out of time) hands movement back. */
    fun settle() {
        val it = crossing.iterator()
        while (it.hasNext()) {
            val (player, entry) = it.next()
            val (dest, left) = entry
            if (player.isSlotAssigned && player.coords != dest && left > 1) {
                crossing[player] = dest to left - 1
                continue
            }
            player.forcedRoute = false
            player.routeDestination.clear()
            player.tempMoveSpeed = null
            player.resetPendingFaceSquare()
            if (player.isSlotAssigned && player.coords != dest) org.rsmod.game.entity.util.PathingEntityCommon.telejump(player, collision ?: return, dest)
            it.remove()
        }
    }

    /** Set by [SoloRaidScript] at startup. */
    var collision: org.rsmod.routefinder.collision.CollisionFlagMap? = null

    private const val CROSS_GRACE = 2
    private const val PASS_TICKS = 2
    private const val BOT_PASS_TICKS = 1
}

/** Names of locs by id, for the room's handlers. */
fun locName(id: Int): String = RSCM.getReverseMapping(RSCMType.LOC, id)
