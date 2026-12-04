package org.rsmod.content.raids.tob.solo

import com.github.michaelbull.logging.InlineLogger
import dev.openrune.rscm.RSCM
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import jakarta.inject.Inject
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
import org.rsmod.api.player.stat.baseHitpointsLvl
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.player.stat.stat
import org.rsmod.api.player.stat.statAdd
import org.rsmod.api.player.stat.statBase
import org.rsmod.api.player.stat.statBoost
import org.rsmod.api.player.syncPrayerOverrides
import org.rsmod.api.player.vars.varMoveSpeed
import org.rsmod.api.repo.region.RegionTemplate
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
import org.rsmod.api.spells.MagicSpellRegistry
import org.rsmod.content.raids.tob.bloat.RaidBots
import org.rsmod.content.raids.tob.solo.SoloRaidScript.Companion.EXIT
import org.rsmod.content.raids.tob.solo.SoloRaidScript.Companion.VIEW_DISTANCE
import org.rsmod.game.cheat.Cheat
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.movement.MoveSpeed
import org.rsmod.map.CoordGrid
import org.rsmod.map.util.Bounds
import org.rsmod.plugin.module.PluginModule
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * The Theatre's bot teams: crews playing a room beside people or on their own, watched from outside the barrier, and the
 * test harnesses that run them (`TOB_TRIO`, `TOB_WATCH`, `TOB_SELFTEST`). The public rooms reach them through [TobBotHooks].
 */
class SoloBotTeams
@Inject
constructor(
    private val raids: SoloRaids,
    private val d: SoloDeps,
    private val protectedAccess: ProtectedAccessLauncher,
    private val bots: RaidBots,
    private val spells: MagicSpellRegistry,
    private val config: org.rsmod.api.server.config.ServerConfig,
) : PluginScript(), TobBotHooks {
    private val auto = HashSet<Player>()
    private val logger = InlineLogger()

    override fun ScriptContext.startup() {
        for ((name, where) in WATCH_ROOMS) for (size in WATCH_SIZES.getValue(where)) watchCommand(name, where, size)
        if (!config.gameplay.tobBots) return
        raids.bots = this@SoloBotTeams
        raids.rewatch = { p -> rewatch(p) }
        raids.gearUp = { group, at -> gearUp(group, at) }
        SoloBarrier.onStarted = { room -> followIn(room) }
        System.getenv("TOB_TRIO")?.toIntOrNull()?.let { teams ->
            org.rsmod.api.player.PracticeSettings.forceNoDeaths = true
            onEvent<GameLifecycle.StartCycle> { if (d.mapClock.cycle == SELF_TEST_AT) startTrios(teams) }
        }
        System.getenv("TOB_WATCH")?.let { spec ->
            val (teams, runs) = spec.split(':').map { it.toInt() }
            val size = System.getenv("TOB_TRIO_SIZE")?.toIntOrNull() ?: 3
            val left = HashMap<Player, Int>()
            org.rsmod.api.player.PracticeSettings.forceNoDeaths = true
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
            org.rsmod.api.player.PracticeSettings.forceNoDeaths = true
            onEvent<GameLifecycle.StartCycle> {
                if (d.mapClock.cycle != SELF_TEST_AT || rooms.isEmpty()) return@onEvent
                val bot = bots.spawn("Solo", EXIT, SELF_TEST_GEAR, emptyList()) ?: return@onEvent
                auto += bot
                travel(bot, rooms.removeFirst())
                selfTestQueue = rooms
            }
        }
    }

    private fun travel(player: Player, room: TobRoom, access: ProtectedAccess? = null) {
        raids.travel?.invoke(player, room, access)
    }

    private fun close(room: SoloRoom) {
        raids.closeRoom?.invoke(room)
    }

    private suspend fun ProtectedAccess.passage(at: CoordGrid) {
        raids.passage?.invoke(this, at)
    }

    override fun isBot(player: Player): Boolean = player in bots.all

    override fun spawn(name: String, at: CoordGrid): Player? = bots.spawn(name, at, emptyList(), emptyList())

    override fun walk(bot: Player, to: CoordGrid) = bots.walk(bot, to)

    override fun remove(bot: Player) = bots.remove(bot)

    override fun busy(player: Player): Boolean = watching(player) != null

    override fun leave(player: Player): Boolean {
        val watched = watching(player) ?: roomOf(player)?.takeIf { it in trios } ?: return false
        endTrio(watched, player)
        return true
    }

    override fun tick(room: SoloRoom): Boolean {
        val trio = trios[room]
        if (trio != null) {
            trioTick(room, trio)
            return true
        }
        if (room.owner !in auto) return false
        autopilot(room)
        val limit = System.getenv("TOB_ROOM_TICKS")?.toIntOrNull()
        if (limit != null && room.t >= limit && selfTestQueue.isNotEmpty()) {
            travel(room.owner, selfTestQueue.removeFirst())
            return true
        }
        if (room.t % 5 == 0) logger.info { "tobtest ${room.id} t${room.t} ${room.debug()} | player ${room.real(room.owner.coords)} hp ${room.owner.hitpoints}" }
        return false
    }

    override fun autopiloted(player: Player): Boolean = player in auto

    override fun nextRoom(player: Player): TobRoom? = if (player in auto) selfTestQueue.removeFirstOrNull() else null

    override fun toggleAuto(player: Player) {
        if (!auto.remove(player)) {
            auto += player
            player.mes("Autopilot on.")
        } else {
            player.mes("Autopilot off.")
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
        val left = procedure?.let { BloatLibrary.procedure(size, it) }?.values?.toMutableList() ?: mutableListOf()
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
    override fun startGroup(leader: Player, group: TobGroup, where: TobRoom, access: ProtectedAccess?): String? {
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
                if (TobBotsSwitch.refuse(player)) return@cheat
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
        if (procedure != null && (where != TobRoom.BLOAT || BloatLibrary.procedure(size, procedure) == null)) {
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
        // under the room's restart fade (SoloRoom.blink), as every other restart
        room.blink({
            room.reset()
            finished -= room
            readied -= room
            val maiden = room.id == TobRoom.MAIDEN
            for ((k, pair) in crew.withIndex()) {
                val (seat, member) = pair
                if (member in bots.all) refit(member, seat, gearFor(room.id, seats.size, k, seat.role), maiden)
                room.jump(member, room.at(room.entry))
            }
            crewFor(room, crew.map { (seat, bot) -> bot to seat.role }, "")?.let { trios[room] = it }
        })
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
        org.rsmod.content.raids.tob.bloat.fillCharges(bot.worn)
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
    companion object {
        /** The team sizes each room's bots play beside people (rooms not here have no bots for it yet). */
        val BOT_TEAM_SIZES = mapOf(TobRoom.MAIDEN to 3..4, TobRoom.NYLOCAS to 3..3)
        const val SELF_TEST_AT = 30
        const val XARPUS_MAX = 5
        val WATCH_ROOMS = listOf("maiden" to TobRoom.MAIDEN, "bloat" to TobRoom.BLOAT, "nylo" to TobRoom.NYLOCAS, "xarpus" to TobRoom.XARPUS)
        val WATCH_SIZES = mapOf(TobRoom.MAIDEN to 3..4, TobRoom.BLOAT to 1..5, TobRoom.NYLOCAS to 1..5, TobRoom.XARPUS to 1..XARPUS_MAX)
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
    }
}
