package org.rsmod.content.raids.tob.lobby

import com.github.michaelbull.logging.InlineLogger
import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import jakarta.inject.Inject
import org.rsmod.api.enums.TobLobbyEnums
import org.rsmod.api.enums.TobLobbyRubbleEnums
import org.rsmod.api.player.output.PrivateLocs
import org.rsmod.api.game.process.GameLifecycle
import org.rsmod.api.instances.DEFAULT_INSTANCE_GRACE_TICKS
import org.rsmod.api.instances.InstanceAccess
import org.rsmod.api.instances.InstanceArea
import org.rsmod.api.instances.InstanceSpec
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.repo.region.RegionTemplate
import org.rsmod.api.script.onEvent
import org.rsmod.api.script.onOpLoc1
import org.rsmod.api.script.onOpNpc1
import org.rsmod.api.script.onPlayerLogin
import org.rsmod.content.raids.tob.solo.SoloDeps
import org.rsmod.content.raids.tob.solo.SoloRaids
import org.rsmod.content.raids.tob.solo.TobRoom
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.util.PathingEntityCommon
import org.rsmod.game.loc.LocAngle
import org.rsmod.game.loc.LocInfo
import org.rsmod.game.loc.LocShape
import org.rsmod.game.map.Direction
import org.rsmod.map.CoordGrid
import org.rsmod.map.zone.ZoneKey
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext
import org.rsmod.routefinder.flag.CollisionFlag

/**
 * The loading lobby, a shared hall everyone logs into, laid out as OpenScim's: a dark disc under a ring of stars. The six
 * bosses stand frozen mid-fight round it, each in a swirl and a shaft of its own light, with a trapdoor at north, the
 * spawn at south and Verzik's pillars, some crumbling, on the ring between them. Mr. Mordaut and his desk (the bot table)
 * sit on the circle in the middle with bots wandering round it; the party board and the gear stand behind him. The disc
 * is floor decoration over Verzik's arena floor (tiled, so the client has tiles to walk on): tob_lobby_tiles gives every
 * tile its own piece, lit by the bosses and strewn with rubble, and tob_lobby_void_stars scatters starlight on the
 * black round it, all made by tools/lobby-models/gen.py to this same layout.
 */
class TobLobby
@Inject
constructor(private val d: SoloDeps, private val raids: SoloRaids, private val figures: LobbyFigures) : PluginScript() {
    private val logger = InlineLogger()
    private var base: CoordGrid? = null
    private val wanderers = ArrayList<Player>()
    private val pending = HashMap<Player, MutableList<Triple<Int, Int, Int>>>()
    private var wandering = false
    private val trails = HashMap<String, ArrayDeque<CoordGrid>>()

    override fun ScriptContext.startup() {
        onEvent<GameLifecycle.LateCycle> { if (base != null) follow() }
        onEvent<GameLifecycle.StartCycle> {
            val at = base
            if (at == null) {
                if (d.mapClock.cycle >= BUILD_AT) build()
            } else {
                tick(at)
            }
        }
        onPlayerLogin {
            val at = base ?: return@onPlayerLogin
            if (player.accountId < 0) return@onPlayerLogin
            raids.showMode(player)
            pending.remove(player)
            for (i in STATUES.indices) setStatue(player, i, if (raids.isEntry(player)) STATUE_ENTRY else STATUE_NORMAL)
            PathingEntityCommon.telejump(player, d.collision, arrival(at))
        }
        for ((i, entrance) in ENTRANCES.withIndex()) {
            val (npc, room) = entrance
            for (form in listOf(npc, MODE_FORMS[i], RESTING[i], CALM[i], RISING[i])) onOpNpc1(form) { enter(room) }
        }
        raids.onEntryChanged = { player, entry -> switchStatues(player, entry) }
        onOpNpc1(TM19) { mes("TM 19: Behind that door, a random room, role and scale. I'll brief you once it's open.") }
        onOpLoc1(TRAPDOOR) { if (inLobby(player)) mes("The trapdoor's bolted for now: the random raid isn't ready yet.") }
        onOpNpc1(GEAR) { raids.gearStand?.invoke(this) }
    }

    private fun ProtectedAccess.enter(room: TobRoom) {
        val go = raids.travel ?: return
        go(player, room, this)
    }

    private fun inLobby(player: Player): Boolean {
        val at = base ?: return false
        val dx = player.coords.x - at.x
        val dz = player.coords.z - at.z
        return player.coords.level == at.level && dx in 0 until SIZE && dz in 0 until SIZE
    }

    private fun build() {
        val template =
            RegionTemplate.create {
                for (x in 0 until SIZE_ZONES) {
                    for (z in 0 until SIZE_ZONES) {
                        this[x, z, 0] = ZoneKey(FLOOR_ZONE_X + x, FLOOR_ZONE_Z + z, 0)
                    }
                }
            }
        val session =
            d.instances.createServerOwned(
                key = "tob_lobby",
                spec =
                    InstanceSpec(
                        fee = 0,
                        maxPlayers = MAX_PLAYERS,
                        reclaimTicks = Int.MAX_VALUE / 2,
                        graceTicks = DEFAULT_INSTANCE_GRACE_TICKS,
                        area = InstanceArea.template(template),
                        settingsRowId = -1,
                    ),
                access = InstanceAccess.Private,
                currentTick = d.mapClock.cycle,
            )
        val region = session?.let { d.instances.regionOf(it) }
        if (region == null) {
            base = NO_LOBBY
            logger.error { "tob lobby: no instance space" }
            return
        }
        val at = CoordGrid(region.southWest.x, region.southWest.z, 0)
        base = at
        raids.lobby = { arrival(at) }
        raids.inLobby = ::inLobby
        lay(at)
        // each boss is four npcs on one spot, one per look; each player's client is sent only the look their statue
        // varbit names. A look coming into view starts its own stand animation from its first frame, which a multi-npc
        // can't do (the client keeps the base npc's stand animation through every transform)
        forms.clear()
        for ((i, spot) in BOSS_SPOTS.withIndex()) {
            for ((state, type) in listOf(spot.first, RESTING[i], CALM[i], RISING[i]).withIndex()) {
                forms[place(type, at, spot.second, facingIn(spot.second)).slotId] = i to state
            }
        }
        org.rsmod.game.entity.npc.NpcObserverFilter.accept = ::sees
        for ((light, spot) in LIGHTS.zip(BOSS_SPOTS.map { it.second })) loc(light, at, spot, LocAngle.West)
        loc(SYMBOL, at, CENTRE, LocAngle.West)
        solid(place(TEACHER, at, TEACHER_SPOT, Direction.North))
        place(TM19, at, TM19_SPOT)
        solid(place(BOARD, at, BOARD_SPOT))
        solid(place(GEAR, at, GEAR_SPOT))
        crumbling.clear()
        for ((pillar, deg) in PILLARS.zip(PILLAR_DEGREES)) {
            val spot = ring(deg, PILLAR_RING)
            val placed = loc(pillar, at, spot, facingMiddle(spot))
            if (pillar != STANDING) crumbling += placed to pillar
        }
        rubbleTiles.clear()
        for ((zone, type) in TobLobbyRubbleEnums.tob_lobby_rubble_0) {
            val tile = at.translate((zone / SIZE_ZONES) * 8 + 4, (zone % SIZE_ZONES) * 8 + 4)
            rubbleTiles[zone] = tile
            d.locRepo.add(tile, type?.internalName ?: continue, Int.MAX_VALUE, LocAngle.West, RUBBLE_SHAPE)
        }
        loc(TRAPDOOR, at, TRAPDOOR_SPOT, LocAngle.West)
        for ((i, sky) in SKY.withIndex()) loc(sky, at, ring(360.0 / SKY.size * (i + 0.5), SKY_RING), LocAngle.West)
        for ((zone, stars) in TobLobbyEnums.tob_lobby_void_stars) {
            loc(stars?.internalName ?: continue, at, (zone / SIZE_ZONES) * 8 + 4 to (zone % SIZE_ZONES) * 8 + 4, LocAngle.West)
        }
        logger.info { "tob lobby at ${at.x},${at.z}: ${BOSS_SPOTS.size} bosses" }
        System.getenv("TOB_LOBBY_DUMP")?.let { dump(at) }
    }

    /**
     * The disc tile by tile, each its own piece of floor. Off it there's nothing (no floor in the map square either:
     * the copy in .data/raw-cache/map/copies/tob_lobby.toml keeps only the disc), so the void is the client's true
     * black, and nobody walks there.
     */
    private fun lay(at: CoordGrid) {
        val tiles = TobLobbyEnums.tob_lobby_tiles
        for (x in 0 until SIZE) {
            for (z in 0 until SIZE) {
                val out = Math.hypot(x + 0.5 - DISC_CENTRE, z + 0.5 - DISC_CENTRE)
                val tile = at.translate(x, z)
                tiles.getOrNull(x * TILE_KEY + z)?.let { d.locRepo.add(tile, it.internalName, Int.MAX_VALUE, LocAngle.West, LocShape.GroundDecor) }
                if (out > DISC_RADIUS - WALK_MARGIN) d.collision.add(tile.x, tile.z, tile.level, CollisionFlag.BLOCK_WALK)
            }
        }
    }

    /** An NPC centred on [spot] (its south-west tile is offset by half its size), facing the middle. */
    /**
     * Puts [type] down facing [facing]. A turn reaches a client only on the tick it happens, so anyone logging in later
     * sees an npc's spawn direction: that is what has to point the right way (the bosses' and stations' models have
     * their turn to the middle built in, facing south).
     */
    private fun place(type: String, at: CoordGrid, spot: Pair<Int, Int>, facing: Direction = Direction.South): Npc {
        val size = ServerCacheManager.getNpc(type.asRSCM(RSCMType.NPC))?.size ?: 1
        val npc = Npc(type, at.translate(spot.first - size / 2, spot.second - size / 2))
        npc.respawnDir = facing
        d.npcRepo.add(npc, Int.MAX_VALUE)
        npc.respawns = false
        return npc
    }

    private fun loc(type: String, at: CoordGrid, spot: Pair<Int, Int>, angle: LocAngle): LocInfo {
        val def = ServerCacheManager.getObject(type.asRSCM(RSCMType.LOC))
        val turned = angle == LocAngle.North || angle == LocAngle.South
        val w = (if (turned) def?.length else def?.width) ?: 1
        val l = (if (turned) def?.width else def?.length) ?: 1
        return d.locRepo.add(at.translate(spot.first - w / 2, spot.second - l / 2), type, Int.MAX_VALUE, angle, LocShape.CentrepieceStraight)
    }

    /** The quarter turn that points a loc's front (south at angle 0) most nearly at the middle. */
    private fun facingMiddle(spot: Pair<Int, Int>): LocAngle {
        val dx = CENTRE.first - spot.first
        val dz = CENTRE.second - spot.second
        return when {
            Math.abs(dz) >= Math.abs(dx) && dz < 0 -> LocAngle.West
            Math.abs(dz) >= Math.abs(dx) -> LocAngle.East
            dx < 0 -> LocAngle.North
            else -> LocAngle.South
        }
    }

    private fun tick(at: CoordGrid) {
        if (at == NO_LOBBY) return
        val cycle = d.mapClock.cycle
        settleStatues(cycle)
        sceneryForEach(cycle)
        if (cycle % POTATO_CHECK == 0) {
            val tile = at.translate(POTATO_SPOT.first, POTATO_SPOT.second)
            if (d.objRepo.findAll(tile).none { it.type == POTATO.asRSCM(RSCMType.OBJ) }) d.objRepo.add(POTATO, tile, Int.MAX_VALUE)
            val tomatoTile = at.translate(TOMATO_SPOT.first, TOMATO_SPOT.second)
            if (d.objRepo.findAll(tomatoTile).none { it.type == TOMATO.asRSCM(RSCMType.OBJ) }) d.objRepo.add(TOMATO, tomatoTile, Int.MAX_VALUE)
        }
        // with the Theatre's bots on this world they stand in; without them (the UK) the same names just hang about
        val bots = raids.bots
        if (!wandering) {
            wandering = true
            for ((i, name) in BOT_NAMES.withIndex()) {
                val spot = at.translate(ring(i * 360 / BOT_NAMES.size, BOT_RING).first, ring(i * 360 / BOT_NAMES.size, BOT_RING).second)
                (if (bots != null) bots.spawn(name, spot) else figures.spawn(name, spot))?.let { wanderers += it }
            }
        }
        for (bot in wanderers) {
            if (!bot.isSlotAssigned) continue
            val dx = bot.coords.x - at.x - CENTRE.first
            val dz = bot.coords.z - at.z - CENTRE.second
            if (Math.hypot(dx.toDouble(), dz.toDouble()) > BOT_RING + LEASH_SLACK) {
                val spot = ring(Math.toDegrees(Math.atan2(dx.toDouble(), dz.toDouble())), BOT_RING - 1)
                val to = at.translate(spot.first, spot.second)
                if (bots != null) bots.walk(bot, to) else figures.walk(bot, to)
                if (d.random.of(LEASH_SHOUT_ODDS) == 0) bot.say(LEASH[d.random.of(LEASH.size)])
                continue
            }
            if (d.random.of(WANDER_ODDS) == 0) {
                val spot = ring(d.random.of(360), BOT_RING_MIN + d.random.of(BOT_RING - BOT_RING_MIN + 1))
                val to = at.translate(spot.first, spot.second)
                if (bots != null) bots.walk(bot, to) else figures.walk(bot, to)
            }
        }
        if (cycle % PUN_EVERY == 0 && wanderers.isNotEmpty()) {
            val bot = wanderers[d.random.of(wanderers.size)]
            val lines = if (d.random.of(LEASH_CHAT_ODDS) == 0) LEASH else if (bots != null) PUNS else COMING_SOON
            if (bot.isSlotAssigned) bot.say(lines[d.random.of(lines.size)])
        }
    }

    /** Mr. Mordaut's desk and the stations are furniture: nobody walks through them (npcs don't block players). */
    private fun solid(npc: Npc) {
        val size = npc.type.size
        for (dx in 0 until size) for (dz in 0 until size) d.collision.add(npc.coords.x + dx, npc.coords.z + dz, npc.coords.level, CollisionFlag.BLOCK_WALK)
    }

    /**
     * [player]'s mode switched, so the bosses round the hall play it out for them alone: to Entry each plays its attack
     * into its idle, then rests there; back to Normal each climbs to its pose, then its frozen model takes over. Neither
     * moving form is left in place: a client restarts an npc's stand animation when it comes back into view.
     */
    private fun switchStatues(player: Player, entry: Boolean) {
        val now = d.mapClock.cycle
        switchScenery(player, entry, now)
        val due = pending.getOrPut(player) { ArrayList() }
        due.clear()
        for (i in STATUES.indices) {
            val moving = if (entry) CALM[i] else RISING[i]
            setStatue(player, i, if (entry) STATUE_CALM else STATUE_RISING)
            val ticks = TobLobbyEnums.tob_lobby_settle_ticks.getOrNull(npcType(moving)) ?: 0
            due += Triple(now + ticks, i, if (entry) STATUE_ENTRY else STATUE_NORMAL)
        }
    }

    private fun settleStatues(cycle: Int) {
        for ((player, due) in pending.entries.toList()) {
            if (!player.isSlotAssigned) {
                pending.remove(player)
                continue
            }
            due.removeAll { (at, i, value) -> (at <= cycle).also { if (it) setStatue(player, i, value) } }
            if (due.isEmpty()) pending.remove(player)
        }
    }

    /** Verzik's pillars that crumble in Normal (the loc as the map has it, and its crumbled type). */
    private val crumbling = ArrayList<Pair<LocInfo, String>>()

    /** Each fading rubble zone's tile (the zone's middle, on its wall-decoration layer). */
    private val rubbleTiles = HashMap<Int, CoordGrid>()

    /** Per player in the lobby: the rubble step their client shows and wants, and when their pillars settle. */
    private class Scenery(var step: Int, var wanted: Int, var pillarsAt: Int = -1, var pillarsTo: Boolean = false)

    private val scenery = HashMap<Player, Scenery>()

    /**
     * The hall's pillars and fading rubble follow each player's own mode, as the bosses do: the map holds Normal's
     * (five pillars crumbled, all the rubble), and a player on Entry is sent their own changes - the pillars stand whole
     * and half the rubble fades out. A switch plays out for that player alone: the crumbling pillars collapse or rise,
     * the rubble fades a step a tick (room/lobby's 7c133ebe and 050bbfbf, per player).
     */
    private fun switchScenery(player: Player, entry: Boolean, now: Int) {
        val s = scenery[player] ?: return
        s.wanted = if (entry) RUBBLE_STEPS.size else 0
        var longest = 0
        for ((loc, crumbled) in crumbling) {
            // healthy to its own partial crumble (to Normal) or back (to Entry): the loc plays it as it appears
            val moving = (if (entry) PILLAR_RISE else PILLAR_FALL).getValue(crumbled)
            PrivateLocs.addChange(player, loc.coords, moving.asRSCM(RSCMType.LOC), loc.shapeId, loc.angleId)
            longest = maxOf(longest, TobLobbyEnums.tob_lobby_pillar_ticks.getOrNull(locType(crumbled)) ?: 1)
        }
        s.pillarsAt = now + longest
        s.pillarsTo = entry
    }

    private fun sceneryForEach(cycle: Int) {
        val here = d.players.filter { it.isSlotAssigned && inLobby(it) }
        scenery.keys.retainAll(here.toSet())
        for (p in here) {
            var s = scenery[p]
            if (s == null) {
                // arrived: the client has the map's Normal scenery once its build is done (the tick after)
                scenery[p] = Scenery(step = 0, wanted = 0, pillarsAt = cycle + 1, pillarsTo = raids.isEntry(p)).also {
                    if (raids.isEntry(p)) it.wanted = RUBBLE_STEPS.size
                    it.step = -1
                }
                continue
            }
            if (s.pillarsAt in 0..cycle) {
                for ((loc, crumbled) in crumbling) {
                    val type = if (s.pillarsTo) STANDING else crumbled
                    PrivateLocs.addChange(p, loc.coords, type.asRSCM(RSCMType.LOC), loc.shapeId, loc.angleId)
                }
                s.pillarsAt = -1
            }
            if (s.step < 0) {
                // fresh build: straight to where this player's mode leaves the rubble, no fade
                if (cycle >= 0) showRubbleStep(p, s.wanted)
                s.step = s.wanted
                continue
            }
            if (s.step != s.wanted) {
                s.step += Integer.signum(s.wanted - s.step)
                showRubbleStep(p, s.step)
            }
        }
    }

    /** Puts [player]'s fading rubble on fade step [step] (0 solid, RUBBLE_STEPS.size gone). */
    private fun showRubbleStep(player: Player, step: Int) {
        val types = RUBBLE_STEPS.getOrNull(step)
        for ((zone, tile) in rubbleTiles) {
            val type = types?.getOrNull(zone)
            if (type == null) PrivateLocs.del(player, tile, RUBBLE_SHAPE.id, LocAngle.West.id)
            else PrivateLocs.addChange(player, tile, type.id, RUBBLE_SHAPE.id, LocAngle.West.id)
        }
    }

    private fun locType(name: String) = checkNotNull(ServerCacheManager.getObject(name.asRSCM(RSCMType.LOC))) { "no loc $name" }

    /** Npc slot -> which boss and which of its looks (STATUE_*). */
    private val forms = java.util.concurrent.ConcurrentHashMap<Int, Pair<Int, Int>>()

    private fun sees(playerSlot: Int, npcSlot: Int): Boolean {
        val (i, state) = forms[npcSlot] ?: return true
        val player = d.players[playerSlot] ?: return false
        return player.vars[STATUES[i]] == state
    }

    private fun setStatue(player: Player, i: Int, value: Int) {
        org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(player, STATUES[i], value)
    }

    private fun npcType(name: String) = checkNotNull(ServerCacheManager.getNpc(name.asRSCM(RSCMType.NPC))) { "no npc $name" }

    /** The compass direction from [spot] to the middle: each boss stands on one of the eight, so it faces straight in. */
    private fun facingIn(spot: Pair<Int, Int>): Direction {
        val dx = Integer.signum(CENTRE.first - spot.first)
        val dz = Integer.signum(CENTRE.second - spot.second)
        return Direction.entries.first { it.xOff == dx && it.zOff == dz }
    }

    /** Where someone arriving in the lobby lands: a random open tile of the 5x5 round the spawn. */
    private fun arrival(at: CoordGrid): CoordGrid {
        val open =
            (-ARRIVAL_SPREAD..ARRIVAL_SPREAD).flatMap { dx ->
                (-ARRIVAL_SPREAD..ARRIVAL_SPREAD).map { dz -> at.translate(SPAWN.first + dx, SPAWN.second + dz) }
            }.filter { d.collision[it.x, it.z, it.level] == 0 }
        return open.getOrNull(d.random.of(open.size.coerceAtLeast(1))) ?: at.translate(SPAWN.first, SPAWN.second)
    }

    /**
     * Each geared-up team walks behind its leader in single file, run after the tick's movement: the leader's footsteps
     * are kept tile by tile and the nth bot heads for the nth step back. A bot's walk lands next tick, so while the
     * leader has further to go each aims one step nearer (that tile is clear by then). A leader who's gone, or out of the
     * lobby, takes the bots with them.
     */
    private fun follow() {
        for ((name, line) in raids.followers.entries.toList()) {
            val leader = d.players.firstOrNull { it.username == name }
            if (leader == null || !inLobby(leader) || line.none { it.isSlotAssigned }) {
                raids.followers.remove(name)
                trails.remove(name)
                for (bot in line) raids.bots?.remove(bot)
                continue
            }
            val trail = trails.getOrPut(name) { ArrayDeque(listOf(leader.coords)) }
            val last = trail.first()
            val moving = leader.coords != last
            if (moving) {
                val dx = leader.coords.x - last.x
                val dz = leader.coords.z - last.z
                if (Math.abs(dx) > 1 || Math.abs(dz) > 1) trail.addFirst(last.translate(Integer.signum(dx), Integer.signum(dz)))
                trail.addFirst(leader.coords)
                while (trail.size > line.size + 1) trail.removeLast()
            }
            for ((i, bot) in line.withIndex()) {
                val spot = trail.getOrNull(if (moving && leader.routeDestination.isNotEmpty()) i else i + 1) ?: trail.last()
                if (bot.isSlotAssigned && bot.coords != spot) raids.bots?.walk(bot, spot)
            }
        }
    }

    private fun dump(at: CoordGrid) {
        for (z in SIZE - 1 downTo 0) {
            val row = (0 until SIZE).joinToString("") { x -> if (d.collision[at.x + x, at.z + z, 0] == 0) "." else "#" }
            logger.info { "tob lobby map z=${"%02d".format(z)} $row" }
        }
        for ((type, _) in BOSS_SPOTS + listOf(TEACHER to TEACHER_SPOT, TM19 to TM19_SPOT, BOARD to BOARD_SPOT, GEAR to GEAR_SPOT)) {
            val def = ServerCacheManager.getNpc(type.asRSCM(RSCMType.NPC))
            logger.info { "tob lobby npc $type: ${def?.name} size ${def?.size} op1 ${def?.actions?.getOpOrNull(0)}" }
        }
        for (type in PILLARS.distinct() + LIGHTS + listOf(TRAPDOOR, SYMBOL)) {
            val def = ServerCacheManager.getObject(type.asRSCM(RSCMType.LOC))
            logger.info { "tob lobby loc $type: ${def?.name} ${def?.width}x${def?.length} op1 ${def?.actions?.getOpOrNull(0)}" }
        }
    }

    companion object {
        const val BUILD_AT = 5
        const val SIZE_ZONES = 6
        const val SIZE = SIZE_ZONES * 8
        const val MAX_PLAYERS = 2000
        const val FLOOR_ZONE_X = 320
        const val FLOOR_ZONE_Z = 1600
        const val DISC_CENTRE = SIZE / 2 + 0.5
        const val DISC_RADIUS = 20.0
        const val WALK_MARGIN = 0.4
        const val ARRIVAL_SPREAD = 2
        const val TILE_KEY = 64
        const val BOSS_RING = 15
        const val PILLAR_RING = 18.2
        const val STATION_RING = 7.6
        const val STATION_DEGREES = 34
        const val BOT_RING = 7
        const val BOT_RING_MIN = 4
        const val WANDER_ODDS = 12
        const val LEASH_SLACK = 0.5
        const val LEASH_SHOUT_ODDS = 3
        const val LEASH_CHAT_ODDS = 3
        const val PUN_EVERY = 25
        const val POTATO_CHECK = 10
        const val POTATO = "obj.rotten_potato"
        const val TOMATO = "obj.rotten_tomato"
        const val TEACHER = "npc.tob_lobby_teacher"

        /** Mr. Mordaut as each player sees him (by their mode): his ops answer on these, not on [TEACHER]. */
        val TEACHER_FORMS = listOf("npc.tob_lobby_teacher_normal", "npc.tob_lobby_teacher_entry")

        const val TM19 = "npc.tob_lobby_tm19"
        const val BOARD = "npc.tob_lobby_board"
        const val GEAR = "npc.tob_lobby_gear"
        const val TRAPDOOR = "loc.tob_lobby_trapdoor"
        const val SYMBOL = "loc.tob_lobby_symbol"
        const val VOID = "loc.tob_lobby_void"
        const val STANDING = "loc.tob_dungeon_verzik_pillar"
        val RUBBLE_SHAPE = LocShape.WallDecorStraightNoOffset

        /** gen.py's fading rubble at each step of its fade, solid first (zone key -> loc). */
        val RUBBLE_STEPS by lazy {
            listOf(
                TobLobbyRubbleEnums.tob_lobby_rubble_0,
                TobLobbyRubbleEnums.tob_lobby_rubble_1,
                TobLobbyRubbleEnums.tob_lobby_rubble_2,
                TobLobbyRubbleEnums.tob_lobby_rubble_3,
            )
        }

        /** Each crumbling pillar crumbling from whole to its frozen frame, and back up from it (locs animating). */
        val PILLAR_FALL =
            mapOf(
                "loc.tob_lobby_pillar_crumble_1" to "loc.tob_lobby_pillar_fall_1",
                "loc.tob_lobby_pillar_crumble_2" to "loc.tob_lobby_pillar_fall_2",
                "loc.tob_lobby_pillar_crumble_3" to "loc.tob_lobby_pillar_fall_3",
            )
        val PILLAR_RISE =
            mapOf(
                "loc.tob_lobby_pillar_crumble_1" to "loc.tob_lobby_pillar_rise_1",
                "loc.tob_lobby_pillar_crumble_2" to "loc.tob_lobby_pillar_rise_2",
                "loc.tob_lobby_pillar_crumble_3" to "loc.tob_lobby_pillar_rise_3",
            )

        /** Round from north-east, standing pillars between ones starting to crumble (gen.py's PILLARS, in the same order). */
        val PILLARS =
            listOf(
                STANDING,
                "loc.tob_lobby_pillar_crumble_1",
                STANDING,
                "loc.tob_lobby_pillar_crumble_3",
                "loc.tob_lobby_pillar_crumble_2",
                STANDING,
                "loc.tob_lobby_pillar_crumble_1",
                "loc.tob_lobby_pillar_crumble_2",
            )

        /** Each boss's swirl, glow and shaft of light, in BOSS_SPOTS' order. */
        val LIGHTS =
            listOf(
                "loc.tob_lobby_maiden_light",
                "loc.tob_lobby_bloat_light",
                "loc.tob_lobby_nylocas_light",
                "loc.tob_lobby_sotetseg_light",
                "loc.tob_lobby_xarpus_light",
                "loc.tob_lobby_verzik_light",
            )

        /** The stars, a ring of them standing beyond the rim in sixteen pieces, each placed at the middle of its arc. */
        val SKY =
            listOf(
                "loc.tob_lobby_sky_0",
                "loc.tob_lobby_sky_1",
                "loc.tob_lobby_sky_2",
                "loc.tob_lobby_sky_3",
                "loc.tob_lobby_sky_4",
                "loc.tob_lobby_sky_5",
                "loc.tob_lobby_sky_6",
                "loc.tob_lobby_sky_7",
                "loc.tob_lobby_sky_8",
                "loc.tob_lobby_sky_9",
                "loc.tob_lobby_sky_10",
                "loc.tob_lobby_sky_11",
                "loc.tob_lobby_sky_12",
                "loc.tob_lobby_sky_13",
                "loc.tob_lobby_sky_14",
                "loc.tob_lobby_sky_15",
            )
        const val SKY_RING = 22.5
        val NO_LOBBY = CoordGrid(0, 0, 0)
        val CENTRE = SIZE / 2 to SIZE / 2

        /** The tile [radius] out from the middle at [degrees] clockwise from north. */
        fun ring(degrees: Number, radius: Number): Pair<Int, Int> {
            val a = Math.toRadians(degrees.toDouble())
            val r = radius.toDouble()
            return CENTRE.first + Math.round(r * Math.sin(a)).toInt() to CENTRE.second + Math.round(r * Math.cos(a)).toInt()
        }

        val ENTRANCES =
            listOf(
                "npc.tob_lobby_maiden" to TobRoom.MAIDEN,
                "npc.tob_lobby_bloat" to TobRoom.BLOAT,
                "npc.tob_lobby_nylocas" to TobRoom.NYLOCAS,
                "npc.tob_lobby_sotetseg" to TobRoom.SOTETSEG,
                "npc.tob_lobby_xarpus" to TobRoom.XARPUS,
                "npc.tob_lobby_verzik" to TobRoom.VERZIK,
            )

        /** Each boss as each player sees it (its statue varbit), in ENTRANCES' order. */
        val MODE_FORMS: List<String> =
            listOf(
                "npc.tob_lobby_maiden_mode",
                "npc.tob_lobby_bloat_mode",
                "npc.tob_lobby_nylocas_mode",
                "npc.tob_lobby_sotetseg_mode",
                "npc.tob_lobby_xarpus_mode",
                "npc.tob_lobby_verzik_mode",
            )

        /** Each boss's look for one player (the multi-npcs above): Normal, Entry, and the moves between them. */
        val STATUES: List<String> =
            listOf(
                "varbit.tob_lobby_statue_maiden",
                "varbit.tob_lobby_statue_bloat",
                "varbit.tob_lobby_statue_nylocas",
                "varbit.tob_lobby_statue_sotetseg",
                "varbit.tob_lobby_statue_xarpus",
                "varbit.tob_lobby_statue_verzik",
            )
        const val STATUE_NORMAL = 0
        const val STATUE_ENTRY = 1
        const val STATUE_CALM = 2
        const val STATUE_RISING = 3

        /** Each boss on the move for a mode switch: to Entry (calm), and back to Normal (rising). */
        val CALM: List<String> =
            listOf(
                "npc.tob_lobby_maiden_calm",
                "npc.tob_lobby_bloat_calm",
                "npc.tob_lobby_nylocas_calm",
                "npc.tob_lobby_sotetseg_calm",
                "npc.tob_lobby_xarpus_calm",
                "npc.tob_lobby_verzik_calm",
            )
        val RISING: List<String> =
            listOf(
                "npc.tob_lobby_maiden_rising",
                "npc.tob_lobby_bloat_rising",
                "npc.tob_lobby_nylocas_rising",
                "npc.tob_lobby_sotetseg_rising",
                "npc.tob_lobby_xarpus_rising",
                "npc.tob_lobby_verzik_rising",
            )

        /** Each boss on Entry: held still. */
        val RESTING: List<String> =
            listOf(
                "npc.tob_lobby_maiden_resting",
                "npc.tob_lobby_bloat_resting",
                "npc.tob_lobby_nylocas_resting",
                "npc.tob_lobby_sotetseg_resting",
                "npc.tob_lobby_xarpus_resting",
                "npc.tob_lobby_verzik_resting",
            )

        /** Clockwise from the trapdoor: Maiden north-east round to Verzik north-west, the spawn's gap at south. */
        val BOSS_SPOTS = ENTRANCES.zip(listOf(45, 90, 135, 225, 270, 315)) { (npc, _), deg -> npc to ring(deg, BOSS_RING) }
        val PILLAR_DEGREES = listOf(22.5, 67.5, 112.5, 157.5, 202.5, 247.5, 292.5, 337.5)
        val TRAPDOOR_SPOT = ring(0, 17.5)
        val TM19_SPOT = ring(10, 16)
        val SPAWN = ring(180, 7)
        val TEACHER_SPOT = CENTRE.first to CENTRE.second + 1
        val BOARD_SPOT = ring(-STATION_DEGREES, STATION_RING)
        val GEAR_SPOT = ring(STATION_DEGREES, STATION_RING)
        val POTATO_SPOT = CENTRE.first + 3 to CENTRE.second - 4
        val TOMATO_SPOT = CENTRE.first - 3 to CENTRE.second - 4

        val BOT_NAMES = listOf("Verz Harder", "Zik Perfect", "Bloat Goat", "Web Weaver", "Sote Sucker")

        val PUNS =
            listOf(
                "Maiden? I hardly know her.",
                "Bloat's not so bad once you get wind of him.",
                "The Nylocas waved at me, so I waved back.",
                "Sotetseg's maze? I could do it with my eyes closed. That's the problem.",
                "Xarpus gave me a dirty look, so I stopped hitting him.",
                "Verzik's a real web designer.",
                "I'd tell you a Bloat joke, but it stinks.",
                "Bloat's walking in circles again. Relatable.",
                "Mr. Mordaut says no lost ticks or no lunch.",
                "I don't always freeze, but when I do it's on tick.",
                "Verzik keeps bouncing me. Rude.",
                "Five-man scale? I can barely handle a duo.",
                "I came for the theatre. Nobody warned me about the blood.",
                "My scythe's so sharp it cut my raid time.",
            )

        /** Kept inside Mr. Mordaut's circle until their release, and none too happy about it. */
        val LEASH =
            listOf(
                "Let me out!",
                "Let me at 'em!",
                "Hold me back, bro.",
                "Hold me back before I solo Verzik.",
                "Who put this leash on me?",
                "Mr. Mordaut, just unclip me. Five minutes.",
                "I can see Maiden from here. Let me at her!",
                "One step past this line and I'm raiding.",
                "Somebody hold my scythe.",
                "This circle can't hold me forever.",
            )

        /** What they say on a world without bot teammates yet (the UK): their own release is coming. */
        val COMING_SOON =
            listOf(
                "Bot teammates are coming soon. I'm one of them, so be nice.",
                "Five of us, raid-ready. Release is close.",
                "I've been practising my P2 for when they let us in.",
                "Soon you won't need four friends for a five-man. You'll have us.",
                "We're nearly done training. Bloat walks, we walk.",
                "Mr. Mordaut says we're not cleared for the Theatre yet. Soon.",
                "Coming soon: teammates who never miss a freeze. Probably.",
                "I'll tank Maiden for you once we're released. Promise.",
                "Still in testing. I keep standing on the reds.",
                "When we launch, you're carrying me through Sote.",
            )
    }
}
