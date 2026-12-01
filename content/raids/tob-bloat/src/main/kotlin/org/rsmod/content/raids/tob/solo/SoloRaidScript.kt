package org.rsmod.content.raids.tob.solo

import com.github.michaelbull.logging.InlineLogger
import dev.openrune.rscm.RSCM
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import jakarta.inject.Inject
import org.rsmod.api.player.stat.baseHitpointsLvl
import org.rsmod.api.config.constants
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
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.protect.ProtectedAccessLauncher
import org.rsmod.api.player.protect.forcedWalk
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.player.stat.stat
import org.rsmod.api.player.stat.statAdd
import org.rsmod.api.player.stat.statBase
import org.rsmod.api.player.stat.statBoost
import org.rsmod.api.player.syncPrayerOverrides
import org.rsmod.api.player.vars.varMoveSpeed
import org.rsmod.api.repo.region.RegionTemplate
import org.rsmod.api.script.onIfOverlayButton
import org.rsmod.api.script.onCommand
import org.rsmod.api.script.onEvent
import org.rsmod.api.script.onOpLoc1
import org.rsmod.api.script.onOpLoc2
import org.rsmod.api.script.onApNpc1
import org.rsmod.api.script.onOpNpc1
import org.rsmod.api.script.onOpNpc2
import org.rsmod.api.script.onOpNpc3
import org.rsmod.api.script.onPlayerLogin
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
        addSetBinding<org.rsmod.api.npc.hit.NpcHitpointsFloorHook>(SoloFloor::class.java)
        addSetBinding<org.rsmod.api.death.PlayerDeathOverrideHook>(SoloDeath::class.java)
        addSetBinding<org.rsmod.api.death.NpcAttackValidateHook>(SoloAttackable::class.java)
        addSetBinding<org.rsmod.api.player.hook.PlayerTeleportValidateHook>(TobTeleportHook::class.java)
        addSetBinding<org.rsmod.api.player.hook.PlayerObjTakeValidateHook>(SoloSharkTake::class.java)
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
    private val bots: org.rsmod.content.raids.tob.bloat.RaidBots,
    private val spells: org.rsmod.api.spells.MagicSpellRegistry,
) : PluginScript() {
    private val auto = HashSet<Player>()
    private val logger = InlineLogger()

    override fun ScriptContext.startup() {
        // of the Theatre's rooms only Bloat and Maiden stop you moving through a stall (the owner)
        org.rsmod.game.entity.StallRules.holdIn { p -> raids.byOwner.values.any { it.id in STALL_ROOMS && it.contains(p.coords) } }
        org.rsmod.game.entity.StallRules.onStall { p, locked -> raids.byOwner.values.firstOrNull { it is BloatSolo && it.contains(p.coords) }?.let { (it as BloatSolo).stalled(p, locked) } }
        // Hide/Show on the nylocas counter and the instance timer is the client's own (tob_nylo_count_toggle); nothing to do here
        onIfOverlayButton("component.tob_nylo_count:box") {}
        onIfOverlayButton(InstanceTimer.BOX) {}
        raids.travel = { p, r, a -> travel(p, r, a) }
        raids.rewatch = { p -> rewatch(p) }
        raids.returnToLobby = { a -> returnToLobby(a.player, a) }
        raids.startGroup = { leader, group, room, access -> startGroup(leader, group, room, access) }
        raids.gearUp = { group, at -> gearUp(group, at) }
        SoloBarrier.onStarted = { room -> followIn(room) }
        SoloBarrier.partyOf = { p -> raids.partyOf?.invoke(p) }
        if (System.getenv("TOB_NODEATH") != null) org.rsmod.api.player.PracticeSettings.noDeaths = true
        onEvent<GameLifecycle.StartCycle> {
            for (p in raids.teleportedOut.toList()) if (p.isSlotAssigned) returnToLobby(p)
            raids.teleportedOut.clear()
            tickRooms()
        }
        onEvent<GameLifecycle.LateCycle> {
            for (room in raids.byOwner.values.toList()) runCatching { room.late() }.onFailure { e -> logger.error(e) { "tob room late tick" } }
            SoloBarrier.settle()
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
        System.getenv("TOB_TRIO")?.toIntOrNull()?.let { teams ->
            org.rsmod.api.player.PracticeSettings.noDeaths = true
            onEvent<GameLifecycle.StartCycle> { if (d.mapClock.cycle == SELF_TEST_AT) startTrios(teams) }
        }
        System.getenv("TOB_WATCH")?.let { spec ->
            val (teams, runs) = spec.split(':').map { it.toInt() }
            val size = System.getenv("TOB_TRIO_SIZE")?.toIntOrNull() ?: 3
            val left = HashMap<Player, Int>()
            org.rsmod.api.player.PracticeSettings.noDeaths = true
            onEvent<GameLifecycle.StartCycle> {
                if (d.mapClock.cycle == SELF_TEST_AT) {
                    for (i in 1..teams) {
                        val watcher = bots.spawn("Watch$i", EXIT, emptyList(), emptyList()) ?: continue
                        left[watcher] = runs - 1
                        watch(watcher, TobRoom.NYLOCAS, size)
                    }
                }
                for ((watcher, n) in left.entries.toList()) {
                    if (n > 0 && watching(watcher)?.let { it in finished } == true) {
                        left[watcher] = n - 1
                        rewatch(watcher)
                    }
                }
            }
        }
        System.getenv("TOB_SELFTEST")?.let { list ->
            val rooms = ArrayDeque(list.split(',').mapNotNull { TobRoom.parse(it.trim()) })
            org.rsmod.api.player.PracticeSettings.noDeaths = true
            onEvent<GameLifecycle.StartCycle> {
                if (d.mapClock.cycle != SELF_TEST_AT || rooms.isEmpty()) return@onEvent
                val bot = bots.spawn("Solo", EXIT, SELF_TEST_GEAR, emptyList()) ?: return@onEvent
                auto += bot
                travel(bot, rooms.removeFirst())
                selfTestQueue = rooms
            }
        }
        onCommand("tob") {
            desc = "Theatre of Blood, solo: ::tob maiden | bloat | nylo | sote | xarpus | verzik | stop"
            invalidArgs = "Usage: ::tob <room> | stop"
            cheat { tob() }
        }
        onCommand("sethp") {
            desc = "Sotetseg Maze practice only: set your hitpoints for practising shark skips - ::sethp 40"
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
        for (name in ROOM_COMMANDS) {
            onCommand(name) {
                desc = "Theatre of Blood, solo: ::$name (same as ::tob $name)"
                cheat {
                    if (name == "bloat" && args.getOrNull(0)?.lowercase() in BLOAT_PROCEDURE_ARGS) bloatProcedures()
                    else copy(args = listOf(name)).tob()
                }
            }
        }
        for ((name, where) in WATCH_ROOMS) for (size in WATCH_SIZES.getValue(where)) watchCommand(name, where, size)
        for (type in QUEUE_WATCHED) {
            onEvent<org.rsmod.api.npc.events.NpcHitEvents.Modify>(type.asRSCM(RSCMType.NPC).toLong()) { raids.forNpc(npc)?.queued(npc, hit) }
        }
        for (loc in ROOM_LOCS) onOpLoc1(loc) { roomLoc(loc, it.loc.coords, 1) }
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
        onApNpc1("npc.verzik_initial") { (raids.forPlayer(player) as? VerzikSolo)?.begin(this) }
        onOpNpc2("npc.verzik_initial") { returnToLobby(player, this) }
        onOpLoc2(VERZIK_TREASURE_ENTRY) { returnToLobby(player, this) }
        onOpNpc3("npc.verzik_initial") { (raids.forPlayer(player) as? VerzikSolo)?.begin(this) }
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
            "auto" -> if (!auto.remove(player)) { auto += player; player.mes("Autopilot on.") } else player.mes("Autopilot off.")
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
        val watched = watching(player) ?: roomOf(player)?.takeIf { it in trios }
        if (watched != null) {
            endTrio(watched, player)
        } else {
            val room = raids.byOwner[player.username] ?: return player.mes("You're not in the Theatre.")
            close(room)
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
        // into the raid at its start: no surge cooldown carried in
        if (room == TobRoom.MAIDEN) org.rsmod.api.player.SurgeCooldown.clear(player)
        raids.byOwner[player.username]?.let { close(it) }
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
    }

    private fun close(room: SoloRoom) {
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
                    close(room)
                    continue
                }
                room.tick()
                val trio = trios[room]
                if (trio != null) {
                    trioTick(room, trio)
                    continue
                }
                if (room.owner in auto) autopilot(room)
                val limit = System.getenv("TOB_ROOM_TICKS")?.toIntOrNull()
                if (room.owner in auto && limit != null && room.t >= limit && selfTestQueue.isNotEmpty()) {
                    travel(room.owner, selfTestQueue.removeFirst())
                    continue
                }
                if (room.owner in auto && room.t % 5 == 0) logger.info { "tobtest ${room.id} t${room.t} ${room.debug()} | player ${room.real(room.owner.coords)} hp ${room.owner.hitpoints}" }
                val p = room.player() ?: continue
                if (room.cleared && room.id.onLine(room.real(p.coords)) && raids.lineTicks.putIfAbsent(p.username, d.mapClock.cycle - 1) == null) {
                    logger.info { "tob ${room.id}: ${p.username} on the exit line at ${room.real(p.coords)}, clock ${d.mapClock.cycle - 1}" }
                }
                val out = room.cleared && room.walkOn && !room.inArena(room.real(p.coords)) && !p.isDelayed
                if (!out) room.outSince = -1 else if (room.outSince < 0) room.outSince = room.t
                // players walk to the Formidable passage; if they haven't found it a while after leaving, take them on
                val viaPassage = room.owner !in auto && room.hasPassage() && room.t - room.outSince < PASSAGE_GRACE
                if (out && !viaPassage) {
                    val next = room.id.next
                    if (next == null) {
                        room.leftAfterClear()
                    } else if (room.owner in auto && selfTestQueue.isNotEmpty()) {
                        travel(p, selfTestQueue.removeFirst())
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

    private var selfTestQueue = ArrayDeque<TobRoom>()

    /** Tests (`TOB_TRIO=n`): n bot trios, each in its own room (`TOB_TRIO_ROOM`: nylo, the default, or maiden), play it out. */
    private val trios = HashMap<SoloRoom, BotCrew>()

    /** `TOB_TRIO_PARAMS`: a file with one line of crew params per trio (a search's candidates). */
    private val trioParams: List<String> by lazy { System.getenv("TOB_TRIO_PARAMS")?.let { java.io.File(it).readLines() } ?: emptyList() }

    private val barrageButton: Int by lazy {
        val obj = dev.openrune.ServerCacheManager.getItem(NyloLoadout.ICE_BARRAGE.asRSCM(dev.openrune.rscm.RSCMType.OBJ))!!
        spells.getObjSpell(obj)!!.component.packed
    }

    private val rushButton: Int by lazy {
        val obj = dev.openrune.ServerCacheManager.getItem(NyloLoadout.ICE_RUSH.asRSCM(dev.openrune.rscm.RSCMType.OBJ))!!
        spells.getObjSpell(obj)!!.component.packed
    }

    private fun startTrios(teams: Int) {
        val where = TobRoom.parse(System.getenv("TOB_TRIO_ROOM") ?: "nylo") ?: TobRoom.NYLOCAS
        val roles =
            when {
                where == TobRoom.XARPUS -> List((System.getenv("TOB_TRIO_SIZE")?.toIntOrNull() ?: NyloRole.TRIO.size).coerceIn(1, XARPUS_MAX)) { NyloRole.Melee }
                where == TobRoom.MAIDEN && System.getenv("TOB_TRIO_SIZE") == "4" -> NyloRole.QUAD
                where == TobRoom.NYLOCAS -> NyloScales.roles((System.getenv("TOB_TRIO_SIZE")?.toIntOrNull() ?: 3).coerceIn(TobGroup.MIN_SIZE, TobGroup.MAX_SIZE)).map(NyloScales::seatRole)
                else -> NyloRole.TRIO
            }
        if (where == TobRoom.BLOAT) {
            val size = System.getenv("TOB_TRIO_SIZE")?.toIntOrNull() ?: 3
            for (i in 1..teams) startBloat("$i", size) ?: return
            return
        }
        for (i in 1..teams) startBotTeam("$i", where, trioParams.getOrNull(i - 1) ?: "", TobGroup.botTeam("${roles.first().name}$i", roles)) ?: return
    }

    /** The group each bot team plays as, by its room. */
    private val groups = HashMap<SoloRoom, TobGroup>()

    /** An all-bot [group] in a fresh room (bots named for their roles, Mage[tag] and so on); null if they can't all log in. */
    private fun startBotTeam(tag: String, where: TobRoom, params: String, group: TobGroup): SoloRoom? {
        require(group.people.isEmpty()) { "a bot team has no people seated" }
        val maiden = where == TobRoom.MAIDEN
        val xarpus = where == TobRoom.XARPUS
        val crew =
            group.seats.mapIndexed { k, seat ->
                val role = seat.role
                val sets = if (xarpus) NyloLoadout.xarpusSets() else gearFor(where, group.size, k, role)
                val again = group.seats.take(k).any { it.role == role }
                seat to spawnCrewBot(if (xarpus) "X${k + 1}_$tag" else "${role.name}$tag${if (again) "_${k + 1}" else ""}", seat, sets, maiden || xarpus)
            }
        if (crew.any { it.second == null }) {
            for ((_, bot) in crew) bot?.let(bots::remove)
            logger.warn { "${where.name.lowercase()} trio $tag: no room for its bots" }
            return null
        }
        val owner = crew[0].second!!
        auto += owner
        for ((_, bot) in crew) raids.undying += bot!!
        travel(owner, where)
        val room = raids.byOwner[owner.username] ?: return null
        for ((_, bot) in crew.drop(1)) {
            room.helpers += bot!!
            org.rsmod.game.entity.util.PathingEntityCommon.telejump(bot, d.collision, room.at(room.entry))
        }
        groups[room] = group
        seated[room] = crew.map { it.second!! }
        trios[room] = crewFor(room, crew.map { it.second!! to it.first.role }, params) ?: return null
        return room
    }

    /**
     * A Bloat bot team of [size] in a fresh room, playing the shipped procedure for that size (bots named for its seats).
     * With a saved [procedure] ([BloatProcedures]), each of its roles goes to a seat doing the same job (stalling or
     * not) and that bot plays the role; seats left over play as before.
     */
    private fun startBloat(tag: String, size: Int, procedure: String? = System.getenv("TOB_BLOAT_ROLES")): SoloRoom? {
        val plan = BloatProcedure.forTeam(size)
        val left = procedure?.let { BloatProcedures.load(size, it) }?.roles?.values?.toMutableList() ?: mutableListOf()
        val roleOf = plan.players.associateWith { seat -> (left.firstOrNull { it.players.single().stall == seat.stall } ?: left.firstOrNull())?.also { left.remove(it) } }
        val crew = plan.players.map { seat -> seat to bots.spawn("${seat.name.replace(" ", "")}$tag", EXIT, BloatCrew.GEAR, BloatCrew.pack(seat, roleOf[seat])) }
        if (crew.any { it.second == null }) {
            for ((_, bot) in crew) bot?.let(bots::remove)
            logger.warn { "bloat team $tag: no room for its bots" }
            return null
        }
        for ((_, bot) in crew) {
            kit(bot!!, TobSeat(NyloRole.Melee), maiden = true)
            raids.undying += bot
        }
        val owner = crew[0].second!!
        auto += owner
        travel(owner, TobRoom.BLOAT)
        val room = raids.byOwner[owner.username] as? BloatSolo ?: return null
        for ((_, bot) in crew.drop(1)) {
            room.helpers += bot!!
            org.rsmod.game.entity.util.PathingEntityCommon.telejump(bot, d.collision, room.at(room.entry))
        }
        groups[room] = TobGroup.botTeam(owner.username, List(crew.size) { NyloRole.Melee })
        trios[room] = BloatCrew(room, crew.map { (seat, bot) -> bot!! to seat }, bots, plan, crew.mapNotNull { (seat, bot) -> roleOf[seat]?.let { bot!! to it } }.toMap())
        return room
    }

    /** Each team's members in seat order (Player 1 first), people and bots, by its room. */
    private val seated = HashMap<SoloRoom, List<Player>>()
    private var groupRuns = 0

    private fun roomOf(player: Player): SoloRoom? = raids.byOwner[player.username] ?: seated.entries.firstOrNull { player in it.value }?.key

    /**
     * The lobby's Start: [leader]'s [group] goes to the corridor outside [where], each person in their seat and a bot,
     * kitted for it, in every other one. The bots wait outside for one of the people to start the room. Null once it's
     * done, else why it can't be.
     */
    private fun startGroup(leader: Player, group: TobGroup, where: TobRoom, access: ProtectedAccess? = null): String? {
        val people = group.people.map { name -> d.players.firstOrNull { it.username == name } ?: return "$name isn't online." }
        if (people.any { roomOf(it) != null || watching(it) != null }) return "Someone in the team is already in the Theatre."
        if (group.bots.isNotEmpty()) {
            val sizes = BOT_TEAM_SIZES[where] ?: return "There are no bots for ${where.label} yet: seat only people, or start at the Maiden."
            if (group.size !in sizes) return "The bots play ${where.label} as a team of ${sizes.first}${if (sizes.last > sizes.first) " to ${sizes.last}" else ""} for now."
        }
        val maiden = where == TobRoom.MAIDEN
        val tag = "g${++groupRuns}"
        val geared = ArrayDeque(raids.followers.remove(leader.username)?.filter { it.isSlotAssigned && it in bots.all } ?: emptyList())
        if (geared.size != group.bots.size) {
            for (bot in geared) bots.remove(bot)
            geared.clear()
        }
        val members =
            group.seats.mapIndexed { k, seat ->
                val sets = gearFor(where, group.size, k, seat.role)
                seat.person?.let { name -> people.first { it.username == name } }
                    ?: geared.removeFirstOrNull()?.also { refit(it, seat, sets, maiden) }
                    ?: spawnCrewBot("${seat.role.name}$tag", seat, sets, maiden)
            }
        if (members.any { it == null }) {
            for (m in members) if (m != null) bots.remove(m)
            return "There's no room for the bots right now."
        }
        val team = members.map { it!! }
        for (p in team) if (p in bots.all) raids.undying += p
        travel(leader, where, access)
        val room = raids.byOwner[leader.username]
        if (room == null) {
            for (p in team) if (p in bots.all) bots.remove(p)
            return "No instance space free; try again shortly."
        }
        for (p in team) {
            if (p === leader) continue
            room.helpers += p
            org.rsmod.game.entity.util.PathingEntityCommon.telejump(p, d.collision, room.at(room.entry))
            if (p in bots.all) continue
            p.npcViewDistance = VIEW_DISTANCE
            p.playerViewDistance = VIEW_DISTANCE
            TobHud.open(p, d.eventBus)
            p.mes("${leader.displayName} takes the team to ${where.label}.")
        }
        groups[room] = group
        seated[room] = team
        if (group.bots.isNotEmpty()) trios[room] = crewFor(room, team.zip(group.roles), "") ?: return "The bots can't play ${where.label}."
        return null
    }

    private fun crewFor(room: SoloRoom, members: List<Pair<Player, NyloRole>>, params: String): BotCrew? =
        when (room) {
            is MaidenSolo -> MaidenCrew(room, members, bots, d.mapClock, barrageButton, rushButton, MaidenCrewParams.parse(params))
            is NyloSolo -> NyloCrew(room, members, bots, d.mapClock, barrageButton)
            is XarpusSolo -> XarpusCrew(room, members.map { it.first }, bots, d.mapClock)
            else -> null
        }

    /** `::tob watch [maiden]`: a bot trio plays the room (Nylocas unless named) and you watch from just outside it. */
    private val spectators = HashMap<SoloRoom, MutableList<Player>>()
    private var watchRuns = 0


    /** Trios whose run is over, kept up while someone is still watching in the room. */
    private val finished = HashSet<SoloRoom>()

    /** `::<room><size> bots`: a bot team of that size plays the room and you watch it from outside the barrier. */
    private fun ScriptContext.watchCommand(name: String, where: TobRoom, size: Int) {
        onCommand("$name$size") {
            desc = "Watch a bot team of $size play ${where.label}: ::$name$size bots"
            cheat {
                when (args.getOrNull(0)?.lowercase()) {
                    "bots" -> watch(player, where, size, args.getOrNull(1)?.lowercase())
                    "blert" -> player.mes("No Blert replays for ${where.label} yet: ::$name$size bots")
                    else -> player.mes("::$name$size bots")
                }
            }
        }
    }

    /** Watching from your own room (or another team) leaves it first, as ::tob stop does. */
    private fun watch(player: Player, where: TobRoom, size: Int, procedure: String? = null) {
        if (procedure != null && (where != TobRoom.BLOAT || BloatProcedures.load(size, procedure) == null)) {
            return player.mes("No ${size}s Bloat procedure '$procedure' (::bloat procedures lists them).")
        }
        watching(player)?.let { endTrio(it) }
        raids.byOwner[player.username]?.let { close(it) }
        val tag = "w${++watchRuns}"
        val room =
            when (where) {
                TobRoom.BLOAT -> startBloat(tag, size, procedure)
                else -> startBotTeam(tag, where, "", TobGroup.botTeam(player.username, watchRoles(where, size)))
            } ?: return player.mes("No room for a bot team right now.")
        spectators.getOrPut(room) { ArrayList() } += player
        room.watchers += player
        player.npcViewDistance = VIEW_DISTANCE
        player.playerViewDistance = VIEW_DISTANCE
        room.jump(player, room.at(room.entry))
        TobHud.open(player, d.eventBus)
        player.mes("A bot team of $size takes on ${where.label}; you watch from outside the barrier with them (nothing targets you).")
    }

    private fun watchRoles(where: TobRoom, size: Int): List<NyloRole> =
        when (where) {
            TobRoom.MAIDEN -> if (size == 4) NyloRole.QUAD else NyloRole.TRIO
            TobRoom.NYLOCAS -> NyloScales.roles(size).map(NyloScales::seatRole)
            else -> List(size) { NyloRole.Melee }
        }

    private fun watching(player: Player): SoloRoom? = spectators.entries.firstOrNull { player in it.value }?.key

    /**
     * The potato's Restart room while watching a bot team, or in a team with bots: the room and its bots start over from
     * outside the barrier. Someone watching stays put; the team's people go back outside with the bots.
     */
    private fun rewatch(player: Player): Boolean {
        val room = watching(player) ?: roomOf(player)?.takeIf { it in trios } ?: return false
        val seats = groups[room]?.seats ?: return false
        val crew = seats.zip(seated[room] ?: (listOf(room.owner) + room.helpers))
        room.reset()
        finished -= room
        readied -= room
        val maiden = room.id == TobRoom.MAIDEN
        for ((k, pair) in crew.withIndex()) {
            val (seat, member) = pair
            if (member in bots.all) refit(member, seat, gearFor(room.id, seats.size, k, seat.role), maiden)
            org.rsmod.game.entity.util.PathingEntityCommon.telejump(member, d.collision, room.at(room.entry))
        }
        trios[room] = crewFor(room, crew.map { (seat, bot) -> bot to seat.role }, "") ?: return false
        return true
    }

    /** Ends a bot team's room: its bots log out, and anyone in it but [leaving] (who makes their own way) goes to the lobby. */
    private fun endTrio(room: SoloRoom, leaving: Player? = null) {
        val crew = seated[room] ?: (listOf(room.owner) + room.helpers)
        for (p in crew) {
            if (p in bots.all || p === leaving || !p.isSlotAssigned) continue
            TobHud.close(p, d.eventBus)
            p.npcViewDistance = null
            p.playerViewDistance = null
            val dest = raids.lobby?.invoke() ?: EXIT
            protectedAccess.launch(p) { telejump(dest, TeleportType.Exempt) }
            p.mes("Your team returns to the lobby.")
        }
        trios.remove(room)
        groups.remove(room)
        seated.remove(room)
        readied.remove(room)
        finished.remove(room)
        auto.remove(room.owner)
        close(room)
        room.watchers.clear()
        for (p in crew) {
            raids.undying -= p
            SoloBarrier.noAsk -= p
            bots.remove(p)
        }
        for (p in spectators.remove(room) ?: emptyList()) {
            TobHud.close(p, d.eventBus)
            p.npcViewDistance = null
            p.playerViewDistance = null
        }
    }

    /** The lobby's Gear up: [group]'s bot seats in their Maiden kit at [at], in seat order (none if any can't spawn). */
    private fun gearUp(group: TobGroup, at: CoordGrid): List<Player>? {
        val quad = group.size == 4
        val tag = "g${++groupRuns}"
        val spawned = ArrayList<Player>()
        for (seat in group.seats.filter { it.person == null }) {
            val bot = spawnCrewBot("${seat.role.name}$tag", seat, NyloLoadout.maidenSets(seat.role, quad), true)
            if (bot == null) {
                for (b in spawned) bots.remove(b)
                return null
            }
            org.rsmod.game.entity.util.PathingEntityCommon.telejump(bot, d.collision, at)
            spawned += bot
        }
        return spawned
    }

    private fun spawnCrewBot(name: String, seat: TobSeat, sets: List<GearSet>, maiden: Boolean): Player? {
        val bot = bots.spawn(name, EXIT, NyloLoadout.worn(sets), packFor(seat, sets, maiden)) ?: return null
        kit(bot, seat, maiden)
        return bot
    }

    private fun packFor(seat: TobSeat, sets: List<GearSet>, maiden: Boolean): List<String> {
        val role = seat.role
        val extra = if (!maiden) NyloLoadout.nyloExtras(role) else if (role.freezes) NyloLoadout.ANCIENT_RUNES + NyloLoadout.SURGE + NyloLoadout.DIAMOND_BOLTS else NyloLoadout.LUNAR_RUNES + NyloLoadout.SURGE + NyloLoadout.BOOK
        val swap = if (seat.book == SeatBook.LunarSwap) NyloLoadout.LUNAR_RUNES else emptyList()
        return (NyloLoadout.pack(role, sets) + extra + swap).distinct()
    }

    /** The gear seat [k] of a team of [size] walks into [where] with: at the Nylocas, the kit its policy picks from. */
    private fun gearFor(where: TobRoom, size: Int, k: Int, role: NyloRole): List<GearSet> =
        when (where) {
            TobRoom.MAIDEN -> NyloLoadout.maidenSets(role, size == 4)
            TobRoom.NYLOCAS -> NyloScales.roles(size)[k].sets
            else -> NyloLoadout.sets(role)
        }

    /** Back to a fresh bot's gear and pack (a restarted room: supplies, charges and ammo as they walked in with). */
    private fun refit(bot: Player, seat: TobSeat, sets: List<GearSet>, maiden: Boolean) {
        for (slot in 0 until bot.worn.size) bot.worn[slot] = null
        for (slot in 0 until bot.inv.size) bot.inv[slot] = null
        for ((slot, obj) in NyloLoadout.worn(sets)) bot.worn[slot] = org.rsmod.game.inv.InvObj(obj)
        for ((i, obj) in packFor(seat, sets, maiden).withIndex()) bot.inv[i] = org.rsmod.game.inv.InvObj(obj)
        kit(bot, seat, maiden)
        for (stat in BOT_STATS) bot.statMap.setCurrentLevel(stat, bot.statBase(stat).toByte())
        org.rsmod.api.player.SpellResets.reset(bot)
        bot.clearInteractionRoute()
        bot.resetFaceEntity()
        bot.frozen = false
        bot.actionDelay = d.mapClock.cycle
        org.rsmod.api.player.SurgeCooldown.clear(bot)
        bot.rebuildAppearance()
    }

    private fun kit(bot: Player, seat: TobSeat, maiden: Boolean) {
        val role = seat.role
        val stacks = NyloLoadout.SPELL_RUNES + NyloLoadout.CHINCHOMPAS + NyloLoadout.DIAMOND_BOLTS
        for (slot in 0 until bot.inv.size) {
            val obj = bot.inv[slot] ?: continue
            val rune = stacks.firstOrNull { it.asRSCM(dev.openrune.rscm.RSCMType.OBJ) == obj.id } ?: continue
            bot.inv[slot] = org.rsmod.game.inv.InvObj(rune, RUNES)
        }
        val ammo = if (maiden) NyloLoadout.RUBY_BOLTS else NyloLoadout.BOLTS
        bot.worn[dev.openrune.util.Wearpos.Quiver.slot] = org.rsmod.game.inv.InvObj(ammo, RUNES)
        org.rsmod.content.raids.tob.bloat.fillCharges(bot.inv)
        val arrows = if (maiden) NyloLoadout.SEEKING_ARROWS else NyloLoadout.ARROWS
        org.rsmod.api.player.worn.DizanasQuiver.store(bot, arrows.asRSCM(dev.openrune.rscm.RSCMType.OBJ), RUNES)
        val book = if (seat.book == SeatBook.LunarSwap) LUNARS else if (role.freezes) ANCIENTS else if (maiden) LUNARS else ARCEUUS
        book?.let { org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(bot, "varbit.spellbook", it) }
        bot.varMoveSpeed = org.rsmod.game.movement.MoveSpeed.Run
    }

    /** A bot walking in as a team does: fully potted (super combat, ranging, saturated heart), full spec, prayers up. */
    private fun potUp(bot: Player) {
        for (stat in MELEE_STATS) bot.statBoost(stat, SUPER_COMBAT_BOOST, SUPER_COMBAT_PERCENT)
        bot.statBoost("stat.ranged", RANGING_BOOST, RANGING_PERCENT)
        bot.statBoost("stat.magic", HEART_BOOST, HEART_PERCENT)
        org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(bot, "varp.sa_energy", FULL_SPEC)
        org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(bot, "varbit.dizanas_quiver_ammo_save", QUIVER_ASSEMBLER)
        for (unlock in PRAYER_UNLOCKS) org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(bot, unlock, 1)
        for (prayer in OFFENSIVE_PRAYERS) org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(bot, prayer, 1)
        bot.syncPrayerOverrides()
    }

    /** A trio's tick: start on a 4 like a team does, then play until the crew's run is over. */
    private fun trioTick(room: SoloRoom, trio: BotCrew) {
        val crew = seated[room] ?: (listOf(room.owner) + room.helpers)
        val people = crew.filter { it !in bots.all }
        if (room.t < 0) {
            if (d.mapClock.cycle - room.builtAt < 4) return
            if (people.isNotEmpty()) return ready(room, trio, crew)
            if (trio.walksIn) return walkIn(room, trio, crew)
            // entering on the right tick (Blert: wave 1 on room tick 4, Vasilias on a multiple of 4)
            if (room.instanceTick != TRIO_START_TICK) return
            for ((p, at) in crew.zip(trio.starts())) org.rsmod.game.entity.util.PathingEntityCommon.telejump(p, d.collision, room.at(at))
            for (p in crew) {
                if (p !in bots.all) continue
                potUp(p)
                trio.prepare(p)
            }
            room.start()
            return
        }
        for (p in crew) {
            if (p !in bots.all) continue
            p.runEnergy = org.rsmod.api.config.constants.run_max_energy
            val missing = p.statBase("stat.prayer") - p.stat("stat.prayer")
            if (missing > 0) p.statAdd("stat.prayer", missing, 0)
            if (trio.keepsHp) continue
            val hurt = p.statBase("stat.hitpoints") - p.stat("stat.hitpoints")
            if (hurt > 0) p.statAdd("stat.hitpoints", hurt, 0)
        }
        val watchers = spectators[room].orEmpty()
        if (room in finished) {
            if ((watchers + people).none { it.isSlotAssigned && room.contains(it.coords) }) endTrio(room)
            return
        }
        trio.tick()
        val linger = if (watchers.isNotEmpty()) WATCH_LINGER else 0
        val done = trio.doneAt()
        if (done < 0 || room.t < done + linger) return
        logger.info { "${room.id.name.lowercase()} trio ${room.owner.username}: ${trio.summary()}" }
        val staying = (watchers + people).filter { it.isSlotAssigned }
        if (staying.isEmpty()) return endTrio(room)
        for (p in staying) p.mes("The bots are done: ${trio.summary()}. Restart room on the potato for another run; the vyrewatch takes you back to the lobby.")
        finished += room
    }

    /** Crews whose bots have potted up outside the barrier. */
    private val readied = HashSet<SoloRoom>()

    /** Potted up outside, the bots click Pass on the barrier together on the tick a team goes in (wave 1 on room tick 4). */
    private fun walkIn(room: SoloRoom, trio: BotCrew, crew: List<Player>) {
        val team = crew.filter { it in bots.all }
        val tiles = trio.starts()
        if (readied.add(room)) {
            for (p in team) {
                val at = tiles.getOrNull(crew.indexOf(p)) ?: room.entry
                if (room.real(p.coords) != at) org.rsmod.game.entity.util.PathingEntityCommon.telejump(p, d.collision, room.at(at))
                potUp(p)
                trio.prepare(p)
                SoloBarrier.noAsk += p
            }
            return
        }
        if (trio.enter()) return
        if (room.instanceTick != Math.floorMod(TRIO_START_TICK - CLICK_LEAD, INSTANCE_CYCLE)) return
        val barriers = room.findLocs(BARRIER)
        room.passAt = d.mapClock.cycle + 1
        for (p in team) {
            val here = room.real(p.coords)
            val (tile, barrier) = barriers.minByOrNull { (at, _) -> kotlin.math.abs(at.x - here.x) + kotlin.math.abs(at.z - here.z) } ?: return
            bots.opLoc(p, barrier.id, room.at(tile))
        }
    }

    /** A team with people: the bots pot up outside on their spots, and wait for one of the people to start the room. */
    private fun ready(room: SoloRoom, trio: BotCrew, crew: List<Player>) {
        if (!readied.add(room)) return
        val tiles = trio.starts()
        for ((i, p) in crew.withIndex()) {
            if (p !in bots.all) continue
            val at = if (trio.walksIn) tiles.getOrNull(i) ?: room.entry else room.entry
            if (room.real(p.coords) != at) org.rsmod.game.entity.util.PathingEntityCommon.telejump(p, d.collision, room.at(at))
            potUp(p)
            trio.prepare(p)
            SoloBarrier.noAsk += p
        }
    }

    /** One of a team's people has started [room]: its bots go in with them on the same tick (through the barrier, or on to their spots). */
    private fun followIn(room: SoloRoom) {
        val trio = trios[room] ?: return
        val crew = seated[room] ?: return
        if (crew.all { it in bots.all }) return
        if (!trio.walksIn) {
            for ((p, at) in crew.zip(trio.starts())) if (p in bots.all) org.rsmod.game.entity.util.PathingEntityCommon.telejump(p, d.collision, room.at(at))
            return
        }
        val barriers = room.findLocs(BARRIER)
        for (p in crew) {
            if (p !in bots.all) continue
            val here = room.real(p.coords)
            val (_, barrier) = barriers.minByOrNull { (at, _) -> kotlin.math.abs(at.x - here.x) + kotlin.math.abs(at.z - here.z) } ?: return
            val type = dev.openrune.ServerCacheManager.getObject(barrier.id) ?: return
            protectedAccess.launch(p) { SoloBarrier.pass(this, room, org.rsmod.game.loc.BoundLocInfo(barrier, type).bounds()) }
        }
    }

    /** Tests: the server plays the room's owner - starts the room, attacks what the room says, walks out when clear. */
    private fun autopilot(room: SoloRoom) {
        val p = room.owner
        if (p.isDelayed || !p.isSlotAssigned || d.mapClock.cycle - room.builtAt < 4) return
        if (room.t < 0) {
            org.rsmod.game.entity.util.PathingEntityCommon.telejump(p, d.collision, room.at(room.autoStart))
            SoloRespawn.save(p)
            room.start()
            return
        }
        if (room.cleared) {
            val approach = if (System.getenv("TOB_PASSAGE") != null) room.passageApproach() else null
            if (approach != null) {
                if (p.isAccessProtected) return
                org.rsmod.game.entity.util.PathingEntityCommon.telejump(p, d.collision, room.at(approach.first))
                protectedAccess.launch(p) { passage(room.at(approach.second)) }
                return
            }
            org.rsmod.game.entity.util.PathingEntityCommon.telejump(p, d.collision, room.at(room.entry))
            return
        }
        room.autoAct(p)
        val target = room.autoTarget() ?: return
        // tests: bleed the target so a room's phases come round quickly
        val drain = System.getenv("TOB_DRAIN")?.toIntOrNull() ?: 0
        if (drain > 0 && room.t % 5 == 0 && target.hitpoints > 2) target.hitpoints = (target.hitpoints - target.baseHitpointsLvl * drain / 100).coerceAtLeast(1)
        if (p.interaction == null && target.isSlotAssigned && target.hitpoints > 0) bots.attack(p, target)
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
        val through = CoordGrid(at.x + dx, at.z + dz, at.level)
        if ((dx == 0) != (dz == 0) && room.id.onLine(room.real(through))) forcedWalk(through, crossTiles = PASSAGE_CROSS)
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

        /** The team sizes each room's bots play beside people (rooms not here have no bots for it yet). */
        val BOT_TEAM_SIZES = mapOf(TobRoom.MAIDEN to 3..4, TobRoom.NYLOCAS to 3..3)

        /** NPCs and players in a room drawn from this far (3x the game's 15): the whole room, end to end. */
        const val VIEW_DISTANCE = 45
        const val SELF_TEST_AT = 30
        const val XARPUS_MAX = 5
        val STALL_ROOMS = setOf(TobRoom.BLOAT, TobRoom.MAIDEN)
        val BLOAT_PROCEDURE_ARGS = setOf("save", "procedures")
        val ROOM_COMMANDS = listOf("maiden", "bloat", "nylo", "sote", "xarpus", "verzik")
        val WATCH_ROOMS = listOf("maiden" to TobRoom.MAIDEN, "bloat" to TobRoom.BLOAT, "nylo" to TobRoom.NYLOCAS, "xarpus" to TobRoom.XARPUS)
        val WATCH_SIZES = mapOf(TobRoom.MAIDEN to 3..4, TobRoom.BLOAT to 1..5, TobRoom.NYLOCAS to 1..5, TobRoom.XARPUS to 1..XARPUS_MAX)

        /** NPCs whose hits are judged when thrown (Vasilias's colour, Xarpus's gaze, a nylocas' damage on its way). */
        val QUEUE_WATCHED =
            listOf(
                "npc.tob_nylocas_incoming_melee", "npc.tob_nylocas_incoming_ranged", "npc.tob_nylocas_incoming_magic",
                "npc.tob_nylocas_big_incoming_melee", "npc.tob_nylocas_big_incoming_ranged", "npc.tob_nylocas_big_incoming_magic",
                "npc.tob_nylocas_fighting_melee", "npc.tob_nylocas_fighting_ranged", "npc.tob_nylocas_fighting_magic",
                "npc.tob_nylocas_big_fighting_melee", "npc.tob_nylocas_big_fighting_ranged", "npc.tob_nylocas_big_fighting_magic",
                "npc.nylocas_boss_spawning", "npc.nylocas_boss_melee", "npc.nylocas_boss_ranged", "npc.nylocas_boss_magic", "npc.tob_xarpus_combat",
                "npc.tob_xarpus_static", "npc.tob_xarpus_feeding", "npc.tob_verzik_phase2_armourednylocas")
        const val RUNES = 100_000
        val MELEE_STATS = listOf("stat.attack", "stat.strength", "stat.defence")
        val BOT_STATS = MELEE_STATS + listOf("stat.hitpoints", "stat.ranged", "stat.magic", "stat.prayer")
        const val SUPER_COMBAT_BOOST = 5
        const val SUPER_COMBAT_PERCENT = 15
        const val RANGING_BOOST = 4
        const val RANGING_PERCENT = 10
        const val HEART_BOOST = 4
        const val HEART_PERCENT = 10
        const val FULL_SPEC = 1000
        const val ANCIENTS = 1
        const val LUNARS = 2
        const val ARCEUUS = 3

        /** Bots keep each style's prayer on at once: the same as flicking the right one with every switch. */
        val TRIO_START_TICK = System.getenv("TOB_TRIO_START")?.toIntOrNull() ?: 0
        val OFFENSIVE_PRAYERS = listOf("varbit.prayer_piety", "varbit.prayer_rigour", "varbit.prayer_augury")

        /** Maxed raiders have the scroll prayers: Zeal over Piety (as the sim's melee). */
        val PRAYER_UNLOCKS = listOf("varbit.prayer_zeal_unlocked", "varbit.prayer_deadeye_unlocked", "varbit.prayer_mystic_vigour_unlocked")
        const val WATCH_LINGER = 8

        /** Dizana's quiver set to save ammo as an assembler does: none lands on the floor. */
        const val QUIVER_ASSEMBLER = 2
        const val BARRIER = "loc.tob_arena_barrier"

        /** A Pass click is handled the tick after it's sent: the bots click a tick before the room should start. */
        const val CLICK_LEAD = 1
        const val INSTANCE_CYCLE = 4
        val SELF_TEST_GEAR =
            listOf(
                dev.openrune.util.Wearpos.Hat.slot to "obj.torva_helm",
                dev.openrune.util.Wearpos.RightHand.slot to "obj.scythe_of_vitur",
                dev.openrune.util.Wearpos.Torso.slot to "obj.torva_chest",
                dev.openrune.util.Wearpos.Legs.slot to "obj.torva_legs",
            )
        val EXIT = CoordGrid(3676, 3219, 0)
        const val PASSAGE = "loc.tob_dungeon_walkway_exit_clickbox"
        const val PASSAGE_CROSS = 2
        const val PASSAGE_FADE_TICKS = 2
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
            // a cleared room's barrier lets you through either way, as often as you like (the owner)
            if (!inside && !room.cleared) {
                if (watching && room.t < 0 && room.passAt != player.currentMapClock) return mes("Your party's leader goes in first.")
                if (room.t < 0 && player !in noAsk && !watching) {
                    val missing = partyOf?.invoke(player).orEmpty().filter { !room.contains(it.coords) }
                    if (missing.isNotEmpty()) return mes("Your whole party has to be here first: ${missing.joinToString { it.displayName }}.")
                    val choice = chatMenu("Is your party ready to fight?", "Yes, let's begin.", "No, don't start yet.")
                    if (choice != 0) return
                    SoloRespawn.save(player)
                }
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
            if (!inside && room.t < 0 && !watching) {
                room.start()
                onStarted?.invoke(room)
            }
            val dir =
                when {
                    dest.x > p.x -> constants.em_face_east
                    dest.x < p.x -> constants.em_face_west
                    dest.z > p.z -> constants.em_face_north
                    else -> constants.em_face_south
                }
            // as the game's barrier: you're on the far side from this tick, the walk through drawn over two, and you
            // can't move again until two ticks on, whatever you click (recordings: 640 of 790 crossings; Blert agrees)
            player.clearInteractionRoute()
            anim(PASS_SEQ)
            exactMove(p, dest, delay1 = 0, delay2 = PASS_CYCLES, dir = dir, teleportType = TeleportType.Exempt)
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
    private const val PASS_SEQ = "seq.human_walk_f"
    private const val PASS_CYCLES = 60
    private const val PASS_TICKS = 2
    private const val BOT_PASS_TICKS = 1
}

/** Names of locs by id, for the room's handlers. */
fun locName(id: Int): String = RSCM.getReverseMapping(RSCMType.LOC, id)
