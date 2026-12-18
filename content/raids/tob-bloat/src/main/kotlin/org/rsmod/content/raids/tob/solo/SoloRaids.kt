package org.rsmod.content.raids.tob.solo

import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.rsmod.api.death.PlayerDeathOverrideHook
import org.rsmod.api.instances.InstanceManager
import org.rsmod.api.npc.hit.NpcHitLandHook
import org.rsmod.api.npc.hit.NpcHitpointsFloorHook
import org.rsmod.api.player.deathResetTimers
import org.rsmod.api.player.disablePrayers
import org.rsmod.api.player.hit.modifier.PlayerHitModifier
import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stat.baseHitpointsLvl
import org.rsmod.api.player.stat.statRestoreAll
import org.rsmod.api.player.vars.boolVarBit
import org.rsmod.api.random.GameRandom
import org.rsmod.api.repo.loc.LocRepository
import org.rsmod.api.repo.npc.NpcRepository
import org.rsmod.api.repo.world.WorldRepository
import org.rsmod.game.MapClock
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.PlayerList
import org.rsmod.game.hit.Hit
import org.rsmod.game.queue.WorldQueueList
import org.rsmod.map.CoordGrid
import org.rsmod.routefinder.collision.CollisionFlagMap

/**
 * The rooms of the raid, in order, with the map they're copied from (real tiles). [lineX]/[lineY] is the room's exit
 * line, the tiles just through its Formidable passage: the next room's instance cycle starts from the tick a player
 * stands on it (the same line the client's instance timer starts from).
 */
enum class TobRoom(val label: String, val regions: List<Int>, val level: Int, val minX: Int, val minY: Int, val maxX: Int, val maxY: Int, val lineX: IntRange, val lineY: IntRange, val allLevels: Boolean = false) {
    MAIDEN("The Maiden of Sugadinti", listOf(12613), 0, 3136, 4416, 3199, 4479, 3175..3178, 4421..4421),
    BLOAT("The Pestilent Bloat", listOf(13125), 0, 3264, 4416, 3327, 4479, 3268..3268, 4446..4449),
    NYLOCAS("The Nylocas", listOf(13122), 0, 3264, 4224, 3327, 4287, 3304..3304, 4274..4277),
    SOTETSEG("Sotetseg", listOf(13123, 13379), 0, 3264, 4288, 3391, 4351, 3278..3281, 4292..4292, allLevels = true),
    XARPUS("Xarpus", listOf(12612), 1, 3136, 4352, 3199, 4415, 3169..3171, 4400..4400),
    VERZIK("The Final Challenge", listOf(12611), 0, 3136, 4288, 3199, 4351, IntRange.EMPTY, IntRange.EMPTY);

    fun onLine(real: CoordGrid): Boolean = real.x in lineX && real.z in lineY

    val next: TobRoom?
        get() = entries.getOrNull(ordinal + 1)

    companion object {
        fun parse(s: String): TobRoom? =
            when (s.lowercase()) {
                "maiden", "m", "1" -> MAIDEN
                "bloat", "b", "2" -> BLOAT
                "nylo", "nylocas", "n", "3" -> NYLOCAS
                "sote", "sotetseg", "s", "4" -> SOTETSEG
                "xarp", "xarpus", "x", "5" -> XARPUS
                "verzik", "verz", "v", "6" -> VERZIK
                else -> null
            }
    }
}

/** What every room needs from the server. */
@Singleton
class SoloDeps
@Inject
constructor(
    val instances: InstanceManager,
    val npcRepo: NpcRepository,
    val locRepo: LocRepository,
    val objRepo: org.rsmod.api.repo.obj.ObjRepository,
    val worldRepo: WorldRepository,
    val collision: CollisionFlagMap,
    val random: GameRandom,
    val playerHits: PlayerHitModifier,
    val npcHits: org.rsmod.api.npc.hit.modifier.NpcHitModifier,
    val queues: WorldQueueList,
    val mapClock: MapClock,
    val raids: SoloRaids,
    val players: PlayerList,
    val eventBus: org.rsmod.events.EventBus,
    val bonuses: org.rsmod.api.player.bonus.WornBonuses,
    val playerRepo: org.rsmod.api.repo.player.PlayerRepository,
)

/** Every live solo room, by owner. */
@Singleton
class SoloRaids {
    val byOwner = HashMap<String, SoloRoom>()

    var inLobby: (Player) -> Boolean = { false }

    /** Players whose teleport out of a room was turned into a trip back to the lobby, sent there next cycle. */
    val teleportedOut = LinkedHashSet<Player>()

    /** Bot teammates: a death just tops them back up (they don't eat), so a bot run never resets the room. */
    val undying = HashSet<Player>()

    /** Players playing Entry mode (by username); everyone else plays Normal mode. */
    private val entryMode = HashSet<String>()

    fun isEntry(player: Player): Boolean = player.username in entryMode

    /**
     * Switches Entry/Normal mode: a party's mode is its leader's, so only the leader switches it and the party switches
     * with them; on your own you switch yourself. Rebuilds the room the switcher is at (outside its barrier).
     */
    /** The map clock of each player's last mode switch: one click came in twice on the first switch after login. */
    private val switchedAt = HashMap<String, Int>()

    fun switchMode(player: Player) {
        val now = player.currentMapClock
        val last = switchedAt[player.username]
        if (last != null && now - last in 0..SWITCH_GAP) return
        switchedAt[player.username] = now
        val party = partyOf?.invoke(player)
        if (party != null && party.first() !== player) return player.mes("Only ${party.first().displayName} can switch the party's mode.")
        val entry = !isEntry(player)
        for (p in party ?: listOf(player)) {
            setEntry(p, entry)
            p.mes(if (entry) "The Theatre is now on Entry mode: weaker bosses, unlimited deaths." else "The Theatre is now on Normal mode.")
        }
        val room = byOwner[player.username] ?: return
        travel?.invoke(player, room.id, null)
    }

    fun setEntry(player: Player, entry: Boolean) {
        val changed = entry != isEntry(player)
        if (entry) entryMode += player.username else entryMode -= player.username
        player.entryShown = entry
        if (changed) onEntryChanged?.invoke(player, entry)
    }

    /** Set by the lobby: [Player]'s mode just changed (the bosses round the hall play out the switch for them). */
    var onEntryChanged: ((Player, Boolean) -> Unit)? = null

    /** Tells [player]'s client their mode again (it forgets on login), for Mr. Mordaut's option in the lobby. */
    fun showMode(player: Player) {
        player.entryShown = isEntry(player)
    }

    /** Set by the lobby's parties: the online members of [Player]'s party, leader first (null when they're on their own). */
    var partyOf: ((Player) -> List<Player>?)? = null

    /** Set by the lobby's parties: the team [Player] leads (their seats, bots and roles), null unless they lead one. */
    var teamOf: ((Player) -> TobGroup?)? = null

    /** Set by [SoloRaidScript]: take a player to a room (closing the one they're in); pass the script's access from inside one. */
    var travel: ((Player, TobRoom, ProtectedAccess?) -> Unit)? = null

    /** Set by the bots module: Pass on a barrier of one of its own practice rooms (`::simbloat` and friends). */
    var practiceBarrier: (suspend ProtectedAccess.(org.rsmod.game.loc.BoundLocInfo) -> Unit)? = null

    /** Set by [SoloRaidScript]: leave the room you're in (or a bot team you're watching) for the lobby. */
    var returnToLobby: ((ProtectedAccess) -> Unit)? = null

    /** Set by [SoloRaidScript]: the potato's Restart room for someone watching a bot trio (false: they aren't). */
    var rewatch: ((Player) -> Boolean)? = null

    /** Set by [SoloRaidScript]: the lobby's Start, a team's [TobGroup] taken to a room; null once done, else why not. */
    var startGroup: ((Player, TobGroup, TobRoom, ProtectedAccess?) -> String?)? = null

    /** Set by the lobby once it's built: a tile to arrive on (a random one round its spawn), where leaving the Theatre takes you. */
    var lobby: (() -> CoordGrid)? = null

    /** Set by [SoloRaidScript]: a team's bot seats spawned in their kit at a tile (the lobby's Gear up), null if there's no room. */
    var gearUp: ((TobGroup, CoordGrid) -> List<Player>?)? = null

    /** The world's bots, if it has any. */
    var bots: TobBotHooks? = null

    /** Ends a room's instance (the room script's). */
    var closeRoom: ((SoloRoom) -> Unit)? = null

    /** Walks a player through the Formidable passage at a tile (the room script's). */
    var passage: (suspend (ProtectedAccess, CoordGrid) -> Unit)? = null

    /** Bots geared up in the lobby, following their leader (by username); the leader's Start takes them in as the bot seats. */
    val followers = HashMap<String, List<Player>>()

    /** Set by [org.rsmod.content.raids.tob.bloat.SupplyChest]: its supplies list (the potato's Gear opens it). */
    var supplies: (suspend (ProtectedAccess) -> Unit)? = null

    /** Set by [org.rsmod.content.raids.tob.lobby.GearRack]: its Pre-pot for you alone (the potato's Prepot). */
    var prePot: ((ProtectedAccess) -> Unit)? = null

    /** Set by [org.rsmod.content.raids.tob.bloat.SupplyChest]: the same list without the mode switch (the lobby's gear stand). */
    var gearStand: (suspend (ProtectedAccess) -> Unit)? = null

    fun isLive(room: SoloRoom): Boolean = byOwner[room.owner.username] === room

    /** The map clock on the tick each player last stood on a room's exit line, by username (see [TobRoom.lineX]). */
    val lineTicks = HashMap<String, Int>()

    /** Ticks of every room cleared so far this raid, by username (the "Total" in a wave's message). */
    val raidTicks = HashMap<String, Int>()

    fun forPlayer(player: Player): SoloRoom? = byOwner[player.username]?.takeIf { it.contains(player.coords) }

    /** The room [player] is standing in, theirs or one they're helping in. */
    fun around(player: Player): SoloRoom? = forPlayer(player) ?: byOwner.values.firstOrNull { it.contains(player.coords) }

    fun forNpc(npc: Npc): SoloRoom? = byOwner.values.firstOrNull { it.owns(npc) }

    /** The room [player] is spectating, if any. */
    fun spectating(player: Player): SoloRoom? = byOwner.values.firstOrNull { player in it.spectators }

    /** Set by [SoloRaidScript]: [player] starts spectating [room] (null once done, else why they can't). */
    var spectate: ((Player, SoloRoom, ProtectedAccess?) -> String?)? = null

    /** Set by [SoloRaidScript]: ends [Player]'s spectating and sends them to the lobby with the reason. */
    var sendSpectatorHome: ((Player, String) -> Unit)? = null

    /** Set by the party board: whether the party raiding [room] lets outsiders spectate it. */
    var allowsSpectators: (SoloRoom) -> Boolean = { true }
}

/** Hits on a solo room's NPCs go through the room first (shields, immunities, halving). */
class SoloLand @Inject constructor(private val raids: SoloRaids) : NpcHitLandHook {
    override fun land(npc: Npc, hit: Hit): Int {
        val room = raids.forNpc(npc) ?: return hit.damage
        room.recordHit(npc, hit)
        val dealt = room.land(npc, hit) ?: hit.damage
        room.noteHit(npc, dealt)
        return dealt
    }

    override fun heals(npc: Npc, hit: Hit): Boolean = raids.forNpc(npc)?.healedByHits(npc, hit) == true

    override fun blocksXp(npc: Npc, player: Player, type: org.rsmod.game.hit.HitType): Boolean =
        raids.forNpc(npc)?.blocksXp(npc, player, type) == true

    override fun hidesSplats(npc: Npc): Boolean = raids.forNpc(npc)?.hidesSplats(npc) == true
}

/** A spell splashing on a solo room's NPC goes to the room (Sotetseg's flinch). */
class SoloSplash @Inject constructor(private val raids: SoloRaids) : org.rsmod.api.npc.hit.NpcSplashHook {
    override fun splashed(npc: Npc, source: Player, attackSpeed: Int) {
        val room = raids.forNpc(npc) ?: return
        if (source in room.party()) room.splashed(npc, source, attackSpeed)
    }
}

/**
 * A room's NPC that can't be attacked right now isn't a target: no swing, no message. Where the room says so
 * ([SoloRoom.holdsApproach]) you don't walk up to it either: you stay put and face it. [stopsApproach] is read straight
 * after [validate] on the game thread, so it answers for the denial just made.
 */
class SoloAttackable @Inject constructor(private val raids: SoloRaids) : org.rsmod.api.death.NpcAttackValidateHook {
    private var holdApproach = false

    override val stopsApproach: Boolean
        get() = holdApproach

    override fun validate(player: Player, npc: Npc): org.rsmod.api.death.NpcAttackValidateResult {
        val room = raids.forNpc(npc)
        holdApproach = false
        if (room?.attackable(npc, player) != false) return org.rsmod.api.death.NpcAttackValidateResult.Pass
        holdApproach = room.holdsApproach(npc)
        return org.rsmod.api.death.NpcAttackValidateResult.Deny("")
    }
}

/** Sote's Maze practice shark is there to click for a path, never to take. */
class SoloSharkTake @Inject constructor(private val raids: SoloRaids) : org.rsmod.api.player.hook.PlayerObjTakeValidateHook {
    override fun validateTake(player: Player, obj: org.rsmod.game.obj.Obj, objType: dev.openrune.types.ItemServerType): String? =
        if (raids.byOwner.values.any { (it as? SoteSolo)?.holdsShark(obj) == true }) "" else null
}

/** A room's bosses never die off a hit: the room plays their phases and deaths itself. */
class SoloFloor @Inject constructor(private val raids: SoloRaids) : NpcHitpointsFloorHook {
    override fun floor(npc: Npc, hit: Hit): Int = raids.forNpc(npc)?.floor(npc) ?: 0
}

/** Dying in a solo room: back outside the barrier as you went in, and the room starts over. */
private val DEATH_TRACE = System.getenv("TOB_TRIO_TRACE") != null

class SoloDeath @Inject constructor(private val raids: SoloRaids) : PlayerDeathOverrideHook {
    override suspend fun ProtectedAccess.override(): Boolean {
        if (player in raids.undying) {
            if (DEATH_TRACE) println("botdeath ${player.username} ${raids.around(player)?.debug()}")
            player.statMap.setCurrentLevel("stat.hitpoints", player.baseHitpointsLvl.toByte())
            return true
        }
        val room = raids.around(player) ?: return false
        if (org.rsmod.api.player.PracticeSettings.noDeaths(player)) {
            player.statMap.setCurrentLevel("stat.hitpoints", 1.toByte())
            return true
        }
        // a wipe is everyone down: with the rest of the party still up, they fight on and [player] watches (the owner)
        if (room.othersStanding(player)) SoloRespawn.fall(this, room) else SoloRespawn.respawn(this, room)
        return true
    }
}

private var Player.specialEnergy by org.rsmod.api.player.vars.intVarp("varp.sa_energy")

/** Where a room's barrier sends you, and the setup handed back after a death. */
object SoloRespawn {
    private val setups = java.util.WeakHashMap<Player, Pair<List<org.rsmod.game.inv.InvObj?>, List<org.rsmod.game.inv.InvObj?>>>()

    fun save(player: Player) {
        setups[player] = player.worn.objs.toList() to player.inv.objs.toList()
    }

    /** A room wiped (Nylocas's four pillars down): [player] is put back as after a death, with the setup they went in with. */
    fun restore(player: Player) {
        player.clearInteractionRoute()
        player.resetFaceEntity()
        player.clearQueue("queue.hit")
        player.frozen = false
        player.disablePrayers()
        player.deathResetTimers()
        player.statRestoreAll(dev.openrune.ServerCacheManager.getStats().values.map { dev.openrune.rscm.RSCM.getReverseMapping(dev.openrune.rscm.RSCMType.STAT, it.id) })
        setups[player]?.let { (worn, inv) ->
            for (slot in worn.indices) player.worn[slot] = worn[slot]
            for (slot in inv.indices) player.inv[slot] = inv[slot]
        }
        player.specialEnergy = 1000
        player.runEnergy = org.rsmod.api.config.constants.run_max_energy
        player.rebuildAppearance()
    }

    /** [access]'s player dies with the party fighting on: the death, then they wait out the room in its spectating area. */
    suspend fun fall(access: ProtectedAccess, room: SoloRoom) {
        with(access) {
            stopAction()
            combatClearQueue()
            player.clearQueue("queue.hit")
            delay(2)
            anim("seq.human_death")
            delay(4)
            combatClearQueue()
            player.clearQueue("queue.hit")
            resetAnim()
            player.disablePrayers()
            player.deathResetTimers()
            player.statRestoreAll(dev.openrune.ServerCacheManager.getStats().values.map { dev.openrune.rscm.RSCM.getReverseMapping(dev.openrune.rscm.RSCMType.STAT, it.id) })
            setups[player]?.let { (worn, inv) ->
                for (slot in worn.indices) player.worn[slot] = worn[slot]
                for (slot in inv.indices) player.inv[slot] = inv[slot]
            }
            player.rebuildAppearance()
            room.fall(player)
            mes("You died. You watch the rest of ${room.id.label} from the side, and rejoin your party if they clear it.")
            for (q in (listOf(room.owner) + room.helpers).distinct()) if (q !== player && q.isSlotAssigned && room.contains(q.coords)) q.mes("${player.displayName} has died.")
        }
    }

    suspend fun respawn(access: ProtectedAccess, room: SoloRoom) {
        with(access) {
            stopAction()
            combatClearQueue()
            player.clearQueue("queue.hit")
            delay(2)
            anim("seq.human_death")
            delay(4)
            combatClearQueue()
            player.clearQueue("queue.hit")
            resetAnim()
            player.disablePrayers()
            player.deathResetTimers()
            player.statRestoreAll(dev.openrune.ServerCacheManager.getStats().values.map { dev.openrune.rscm.RSCM.getReverseMapping(dev.openrune.rscm.RSCMType.STAT, it.id) })
            setups[player]?.let { (worn, inv) ->
                for (slot in worn.indices) player.worn[slot] = worn[slot]
                for (slot in inv.indices) player.inv[slot] = inv[slot]
            }
            player.specialEnergy = 1000
            player.runEnergy = org.rsmod.api.config.constants.run_max_energy
            player.rebuildAppearance()
            mes("You died. ${room.id.label} starts over; you're back outside with the setup you went in with.")
            // the game's own line for a room that starts over (ToB QoL resets its room timers on it too)
            for (q in (listOf(room.owner) + room.helpers + player).distinct()) if (q.isSlotAssigned && room.contains(q.coords)) q.mes(WIPE_LINE)
            room.blink({
                room.jump(player, room.at(room.entry))
                room.resets++
                room.reset()
            })
        }
    }
}

/** Collision lookups on a real tile of a room. */
fun SoloRoom.blocked(real: CoordGrid): Boolean {
    val c = at(real)
    return d.collision[c.x, c.z, c.level] and (org.rsmod.routefinder.flag.CollisionFlag.BLOCK_WALK or org.rsmod.routefinder.flag.CollisionFlag.LOC) != 0
}

private var Player.entryShown by boolVarBit("varbit.tob_lobby_entry")

private const val SWITCH_GAP = 1
internal const val WIPE_LINE = "You have failed. The vampyres take pity on you and allow you to try again."
