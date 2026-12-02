package org.rsmod.content.raids.tob.bloat

import org.rsmod.content.raids.tob.solo.TobBotsSwitch
import com.github.michaelbull.logging.InlineLogger
import dev.openrune.types.MoveRestrict
import jakarta.inject.Inject
import org.rsmod.api.game.process.GameLifecycle
import org.rsmod.api.instances.DEFAULT_EMPTY_INSTANCE_RECLAIM_TICKS
import org.rsmod.api.instances.DEFAULT_INSTANCE_GRACE_TICKS
import org.rsmod.api.instances.InstanceAccess
import org.rsmod.api.instances.InstanceArea
import org.rsmod.api.instances.InstanceManager
import org.rsmod.api.instances.InstanceSpec
import org.rsmod.api.instances.RegionLocal
import org.rsmod.api.npc.hit.modifier.NpcHitModifier
import org.rsmod.api.player.hit.modifier.PlayerHitModifier
import org.rsmod.api.player.hook.TeleportType
import org.rsmod.api.player.output.Camera
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccessLauncher
import org.rsmod.api.player.vars.varMoveSpeed
import org.rsmod.api.random.GameRandom
import org.rsmod.api.repo.loc.LocRepository
import org.rsmod.api.repo.npc.NpcRepository
import org.rsmod.api.repo.obj.ObjRepository
import org.rsmod.api.repo.region.RegionTemplate
import org.rsmod.api.repo.world.WorldRepository
import org.rsmod.api.script.onCommand
import org.rsmod.api.script.onEvent
import org.rsmod.content.raids.tob.bloat.sote.SoteIndex
import org.rsmod.content.raids.tob.bloat.sote.SoteLiveRoom
import org.rsmod.content.raids.tob.bloat.sote.SotePlan
import org.rsmod.content.raids.tob.bloat.sote.SoteRules
import org.rsmod.game.MapClock
import org.rsmod.game.cheat.Cheat
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.movement.MoveSpeed
import org.rsmod.map.CoordGrid
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext
import org.rsmod.routefinder.collision.CollisionFlagMap

/**
 * `::simsote [1-5] [way]` - a private Sotetseg room playing the sim's plan live with a team of bots (5 unless given) that
 * crosses the mazes its way (pneck, the default; shark, noneck, redemption, run: [SotePlan.of]); you watch from the west
 * wall, the camera yours. `::simsote [1-5] [way] median | top10 | top50 | slow | time 3:01.2 | seed x12 | stats | stop | log`, as
 * `::simmaiden`; top50 plays a raid whose time is in Blert's top 50 for the team size.
 * `SOTE_SELFTEST=s1,3/s2,2/run/s3,...` plays the seeds in turn (team/way/seed; 5s and pneck if not given).
 */
class VSoteScript
@Inject
constructor(
    private val instances: InstanceManager,
    private val npcRepo: NpcRepository,
    private val objRepo: ObjRepository,
    private val locRepo: LocRepository,
    private val worldRepo: WorldRepository,
    private val mapClock: MapClock,
    private val random: GameRandom,
    private val npcHits: NpcHitModifier,
    private val playerHits: PlayerHitModifier,
    private val protectedAccess: ProtectedAccessLauncher,
    private val bots: RaidBots,
    private val collision: CollisionFlagMap,
) : PluginScript() {
    private val logger = InlineLogger()
    private val rooms = HashMap<String, SoteLiveRoom>()
    private val look by lazy { RaidLook(worldRepo) }

    override fun ScriptContext.startup() {
        onEvent<GameLifecycle.StartCycle> { tickRooms() }
        onEvent<GameLifecycle.LateCycle> { for (room in rooms.values) room.late() }
        onCommand("simsote") {
            desc = "ToB Sotetseg: the sim's plan run live with bots - ::simsote [1-5] [way] [median | top10 | top50 | slow | time m:ss.t | seed s | stats | stop]"
            invalidArgs = "Usage: ::simsote [1-5] [pneck | shark | noneck | redemption | run] [median | top10 | top50 | slow | time m:ss.t | seed s | stats | stop]"
            cheat { if (!TobBotsSwitch.refuse(player)) xarpus() }
        }
        for (size in 1..5) {
            onCommand("simsote$size") {
                desc = "ToB Sotetseg, ${size}s: the sim's plan run live with bots - ::simsote$size bots [way] [median | top10 | top50 | slow | time m:ss.t | seed s]"
                cheat {
                    if (TobBotsSwitch.refuse(player)) return@cheat
                    when (args.getOrNull(0)?.lowercase()) {
                        "bots" -> copy(args = listOf("$size") + args.drop(1)).xarpus()
                        "blert" -> player.mes("No Blert replays for Sotetseg yet: ::simsote$size bots")
                        else -> player.mes("::simsote$size bots [way] [median | top10 | top50 | slow | time m:ss.t | seed s]")
                    }
                }
            }
        }
        System.getenv("SOTE_SELFTEST")?.let {
            val seeds = ArrayDeque(it.ifBlank { "s1" }.split(','))
            onEvent<GameLifecycle.StartCycle> {
                if (mapClock.cycle >= 20 && SELF_TEST !in rooms && seeds.isNotEmpty()) {
                    val entry = seeds.removeFirst().split('/')
                    val team = if (entry.size > 1) entry[0].toInt() else 5
                    val way = if (entry.size > 2) entry[1] else "pneck"
                    open(SELF_TEST, null, team, way, entry.last())
                }
            }
        }
    }

    private fun Cheat.xarpus() {
        val pick = random.of(0, 9999)
        var rest = args.toList()
        val size = rest.firstOrNull()?.toIntOrNull()?.takeIf { it in 1..5 }?.also { rest = rest.drop(1) } ?: 5
        val way = rest.firstOrNull()?.lowercase()?.takeIf { it in SotePlan.WAYS }?.also { rest = rest.drop(1) } ?: "pneck"
        val chosen: SoteIndex.Run? =
            when (rest.getOrNull(0)?.lowercase()) {
                null, "again" -> null
                "stop" -> return rooms[player.username]?.let { close(it); leave(player) } ?: player.mes("You have no Sotetseg room open.")
                "log" -> return rooms[player.username]?.let { it.log = !it.log } ?: Unit
                "stats" -> return player.mes(SoteIndex.stats(size, way))
                "median" -> SoteIndex.median(size, way)
                "top10", "fast" -> SoteIndex.top10(size, way, pick)
                "top50", "blert" -> SoteIndex.top50(size, way, pick)
                "slow" -> SoteIndex.slow10(size, way, pick)
                "time" -> SoteIndex.time(size, way, rest.getOrNull(1) ?: "", pick) ?: return player.mes("::simsote [1-5] time 1:25.2")
                "seed" -> SoteIndex.seed(size, way, rest.getOrNull(1) ?: return player.mes("::simsote [1-5] seed <seed>"))
                else -> return player.mes("::simsote [1-5] [way] [median | top10 | top50 | slow | time m:ss.t | seed s | stats | stop]")
            }
        val seed = chosen?.seed ?: "live${System.nanoTime() % 1_000_000}"
        open(player.username, player, size, way, seed) ?: return player.mes("No instance space free; try again shortly.")
        if (chosen != null) player.mes("Raid ${chosen.seed}: ${chosen.time} (mazes t${chosen.mazes}${if (chosen.deaths > 0) ", ${chosen.deaths} died" else ""}).")
    }

    private fun open(owner: String, player: Player?, team: Int, way: String, seed: String): SoteLiveRoom? {
        rooms.remove(owner)?.let { close(it) }
        val session =
            instances.createServerOwned(
                key = INSTANCE_KEY,
                spec =
                    InstanceSpec(
                        fee = 0,
                        maxPlayers = 6,
                        reclaimTicks = DEFAULT_EMPTY_INSTANCE_RECLAIM_TICKS,
                        graceTicks = DEFAULT_INSTANCE_GRACE_TICKS,
                        area = area(),
                        settingsRowId = -1,
                    ),
                access = InstanceAccess.Private,
                currentTick = mapClock.cycle,
            ) ?: return null
        fun at(x: Int, y: Int, level: Int = 0) = checkNotNull(instances.resolveCoord(session, CoordGrid(x, y, level)))
        val npc = Npc(SoteRules.NPC, at(SoteRules.X, SoteRules.Y))
        npcRepo.add(npc, Int.MAX_VALUE)
        npc.respawns = false
        npc.moveRestrict = MoveRestrict.PassThru
        npc.ignoreCombatInteractions = true
        instances.attachNpc(session.id, npc)
        val room = SoteLiveRoom(session, npc, seed, team, way, { x, y -> at(x, y) }, { x, y -> at(x, y, SoteRules.SHADOW_LEVEL) }, npcRepo, objRepo, locRepo, worldRepo, npcHits, playerHits, protectedAccess, bots, look, collision)
        for (p in room.engine.ps) {
            val bot = bots.spawn(p.name, room.outsideTile(p.i), emptyList(), emptyList()) ?: continue
            bot.varMoveSpeed = MoveSpeed.Run
            room.bots += bot
        }
        rooms[owner] = room
        if (player != null) {
            protectedAccess.launch(player) {
                telejump(at(SoteRules.WATCH_X, SoteRules.WATCH_Y), TeleportType.Exempt)
            }
            player.npcViewDistance = 32
            player.mes("Sotetseg ($team-man, $way, the sim's plan, live) - seed $seed.")
        }
        logger.info { "vsote: room for $owner (instance ${session.id}, $team-man, $way, seed $seed)" }
        return room
    }

    private fun tickRooms() {
        for ((owner, room) in rooms.entries.toList()) {
            try {
                room.tick()
                if (room.finished && owner == SELF_TEST) {
                    logger.info { "vsote selftest done ${room.team}/${room.way}/${room.seed}: end t${room.engine.end} (index: end t${SoteIndex.seed(room.team, room.way, room.seed).end})" }
                    close(room)
                    rooms.remove(owner)
                }
            } catch (e: Exception) {
                logger.error(e) { "vsote: room tick failed" }
            }
        }
    }

    private fun close(room: SoteLiveRoom) {
        for (b in room.bots) {
            look.forget(b)
            bots.remove(b)
        }
        room.bots.clear()
        room.remove()
        instances.end(room.session)
    }

    private fun leave(player: Player) {
        rooms.remove(player.username)
        player.npcViewDistance = null
        Camera.camReset(player)
        protectedAccess.launch(player) { telejump(EXIT, TeleportType.Exempt) }
    }

    /** Her room and the shadow realm beside it (level 3), every level copied. */
    private fun area(): InstanceArea {
        val regions = listOf(SoteRules.REGION, SoteRules.SHADOW_REGION)
        val template =
            RegionTemplate.createLarge {
                copyAllLevels(regions.minOf { it ushr 8 } shl 3, regions.minOf { it and 0xFF } shl 3) {
                    zoneWidth = (regions.maxOf { it ushr 8 } - regions.minOf { it ushr 8 } + 1) * 8
                    zoneLength = (regions.maxOf { it and 0xFF } - regions.minOf { it and 0xFF } + 1) * 8
                    regionZoneX = 0
                    regionZoneZ = 0
                }
            }
        return InstanceArea.template(template, RegionLocal(0, 0, 0, 0, 0), EXIT)
    }

    private companion object {
        const val INSTANCE_KEY = "vsote"
        const val SELF_TEST = "selftest"
        val EXIT = CoordGrid(3222, 3218, 0)
    }
}
