package org.rsmod.content.raids.tob.solo

import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.util.Wearpos
import org.rsmod.api.obj.charges.ObjChargeManager
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.content.raids.tob.bloat.RaidBots
import org.rsmod.game.MapClock
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.interact.InteractionNpc
import org.rsmod.map.CoordGrid
import kotlin.math.max

/**
 * Bot teammates for the Nylocas waves. They fight through the game's own combat (clicks on items, Attack and spells),
 * so their accuracy, damage, attack speed, area hits and switches are the real ones; this class only decides, each
 * tick a bot can act, which nylocas it goes for and with what, or which lane mouth of the next wave it covers. The
 * choice scores every option on [NyloPolicy]'s weights, learned in the stand-alone Nylocas sim (`tools/nylo-sim`).
 * Bots fill whatever roles the people in the room don't: the room reacts to everyone's kills, so the bots react to a
 * person's play as it happens.
 */
class NyloCrew(
    override val room: NyloSolo,
    private val members: List<Pair<Player, NyloRole>>,
    private val bots: RaidBots,
    private val clock: MapClock,
    private val barrage: Int,
) : BotCrew {
    override fun starts(): List<CoordGrid> = members.map { room.entry }

    override val walksIn: Boolean
        get() = true

    override fun doneAt(): Int = room.bossTick

    /** Each member's role for the party's size, seat by seat (people's seats too: the bots plan around them). */
    private val seats: Map<Player, NyloScales.Role> =
        NyloScales.roles(members.size).let { roles -> members.mapIndexed { i, (player, _) -> player to roles[i] }.toMap() }

    /** The ranger and melee walk in with an upgraded Death Charge up; the mage with her Lightbearer on. */
    override fun prepare(bot: Player) {
        val seat = seats[bot] ?: return
        chargeAyak(bot)
        budgetChins(bot)
        if (seat.style == 'G') {
            bots.equip(bot, Wearpos.Ring.slot, NyloLoadout.LIGHTBEARER.asRSCM(RSCMType.OBJ))
            return
        }
        VarPlayerIntMapSetter.set(bot, "varbit.death_charge_scroll_used", 1)
        VarPlayerIntMapSetter.set(bot, "varbit.death_charge_charges", DEATH_CHARGES)
        VarPlayerIntMapSetter.set(bot, DC_ACTIVE, 1)
    }

    /** An Eye of Ayak walks in charged: one with no charges turns uncharged on its first cast and only bashes. */
    private fun chargeAyak(bot: Player) {
        val ayak = NyloLoadout.EYE_OF_AYAK.asRSCM(RSCMType.OBJ)
        for (inv in listOf(bot.worn, bot.inv)) {
            for (slot in 0 until inv.size) {
                if (inv[slot]?.id == ayak) CHARGES.setValue(inv, slot, AYAK_CHARGES, AYAK_CHARGE_COUNT)
            }
        }
    }

    override fun summary(): String =
        "Vasilias at room tick ${room.bossTick} (${raidTime(room.bossTick)}), waves ${room.wavesSpawned}, nulls ${room.nulls}, stalls ${room.stalls}, pillars ${room.pillarsStanding}"

    enum class Weapon(
        val set: GearSet,
        val hits: Char,
        val speed: Int,
        val range: Int,
        val area: Area,
        val stance: Int,
    ) {
        Scythe(NyloLoadout.SCYTHE, 'M', 5, 1, Area.Scythe, 1),
        Smash(NyloLoadout.OBLIGATOR, 'M', 3, 1, Area.Single, 2),
        Thrust(NyloLoadout.OBLIGATOR, 'M', 5, 1, Area.Line, 0),
        Tbow(NyloLoadout.TBOW, 'R', 5, 10, Area.Single, 1),
        Chins(NyloLoadout.CHINS, 'R', 3, 9, Area.Square, 1),
        Crossbows(NyloLoadout.CROSSBOWS, 'R', 2, 6, Area.Single, 1),
        Ayak(NyloLoadout.AYAK, 'G', 3, 8, Area.Single, 3),
        Tome(NyloLoadout.TOME, 'G', 3, 9, Area.Single, 3),
        Barrage(NyloLoadout.BARRAGE, 'G', 5, 10, Area.Square, 0),
        Dinh(NyloLoadout.DINH, 'M', 5, 1, Area.Bash, 0),
        Claws(NyloLoadout.CLAWS, 'M', 4, 1, Area.Single, 1),
        TomeSpec(NyloLoadout.TOME, 'G', 3, 9, Area.Single, 3),
        Blades(NyloLoadout.BLADES, 'M', 4, 1, Area.Single, 1),
    }

    enum class Area { Single, Square, Line, Scythe, Bash }

    private class Plan(val weapon: Weapon, val target: NyloSolo.Target, val victims: List<NyloSolo.Target>, val score: Double, val followed: Boolean = false)

    override fun tick() {
        val now = clock.cycle
        everyone = room.targets()
        if (TRACING && room.wavesSpawned >= TRACE_FROM && room.bossTick < 0 && room.t % 2 == 0) {
            println("nylo ${members[0].first.username} t${room.t} alive " + everyone.joinToString(" ") { "w${it.wave}${if (it.big) "B" else ""}${it.style}:${it.npc.hitpoints}/${room.lifeLeft(it)}${if (it.nulledBy.isNotEmpty()) "n" + it.nulledBy.joinToString("") { p -> p.username.take(2) } else ""}${if (it.doomed) "d" else ""}${if (it.onPillar) "p" + room.real(it.npc.coords).let { c -> "@${c.x},${c.z}" } + if (meleeReach(it)) "+" else "-" else ""}" })
        }
        for ((bot, _) in members) {
            if (!bot.isSlotAssigned || bot.hitpoints <= 0 || bot !in bots.all) continue
            val seat = seats.getValue(bot)
            if (bot.actionDelay != lastDelay[bot]) {
                lastDelay[bot] = bot.actionDelay
                if (bot.actionDelay > now) {
                    val ticks = swings.getOrPut(bot) { ArrayDeque() }
                    ticks.addLast(room.t - 1)
                    if (ticks.size > SWINGS_KEPT) ticks.removeFirst()
                    if (TRACING) swingTrace(bot, seat)
                }
            }
            val holding = position(bot, seat)
            if (bot.actionDelay > now + 1) {
                if (holding) headFor(bot)
                if (seat.style != 'G' && bot.vars[DC_COOLDOWN] == 0) bots.spell(bot, DEATH_CHARGE)
                continue
            }
            guard(bot)
            val plan = if (holding) attack(bot, seat, room.real(bot.coords), policy.weights(seat.key, room.wavesSpawned)) else choose(bot, seat)
            if (TRACING && room.wavesSpawned >= TRACE_FROM && room.bossTick < 0) {
                println("nylo ${members[0].first.username} t${room.t} ${seat.key} " + (plan?.let { "${it.weapon} w${it.target.wave}${if (it.target.big) "B" else ""}${it.target.style}:${it.target.npc.hitpoints} x${it.victims.size}" } ?: "prefire"))
            }
            if (plan != null) act(bot, seat, plan) else if (holding) headFor(bot) else if (bot !in covering) prefire(bot, seat)
        }
    }

    /* ---- the choice */

    private val policy: NyloPolicy = NyloPolicy.forSize(members.size)

    /** The room ticks of each bot's latest attacks (Blert's sequences go by them), and its last action delay. */
    private val swings = HashMap<Player, ArrayDeque<Int>>()
    private val lastDelay = HashMap<Player, Int>()

    private class Slot(val wave: Int, val attack: Int)

    /** A critical attack of Blert's for this bot, when it's due (room tick) and where it's played from. */
    private class Due(val c: NyloSequences.Critical, val tick: Int, val tile: CoordGrid)

    /**
     * [bot]'s next critical attack (NyloSequences.critical): one in the current wave it hasn't made yet, or the next
     * wave's (due from its spawn check). Null: none coming.
     */
    private fun nextCritical(bot: Player, seat: NyloScales.Role): Due? {
        val list = NyloSequences.critical(members.size, seat.key)
        if (list.isEmpty()) return null
        val at = slot(bot)
        for (c in list) {
            if (c.x < 0) continue
            val spawn = when (c.wave) {
                room.wavesSpawned -> room.waveSpawnedAt
                room.wavesSpawned + 1 -> room.nextWaveCheck
                else -> continue
            }
            if (c.wave == at.wave && c.attack < at.attack) continue
            val tick = spawn + c.at
            if (tick < room.t - 1) continue
            return Due(c, tick, CoordGrid(ROOM_X + c.x, ROOM_Z + c.z, 0))
        }
        return null
    }

    /** Whether [bot]'s next attack is one of Blert's critical ones (played as Blert's teams play it). */
    private fun sequenced(bot: Player, seat: NyloScales.Role, slot: Slot): Boolean =
        NyloSequences.critical(members.size, seat.key).any { it.wave == slot.wave && it.attack == slot.attack }

    /** The critical attack each bot is heading for (within its run to the tile plus [CRITICAL_LEAD]), if any. */
    private val heading = HashMap<Player, Due>()

    /**
     * A filler [bot] may throw while heading for a critical attack: from where it stands, with its cooldown and the run
     * on to the tile over before the critical one is due (Blert's players hit, step, hit).
     */
    private fun fits(bot: Player, weapon: Weapon, target: NyloSolo.Target): Boolean {
        val due = heading[bot] ?: return true
        val here = room.real(bot.coords)
        if (dist(here, room.real(target.npc.coords), size(target)) > weapon.range) return false
        return room.t + weapon.speed + (chebyshev(here, due.tile) + 1) / 2 <= due.tick
    }

    /**
     * Head for the tile of [bot]'s next critical attack in time: once it's due within the run there (2 tiles a tick)
     * plus [CRITICAL_LEAD], walk (cooldown or not; walking costs no attack ticks) unless a filler that [fits] goes.
     * True while heading for one.
     */
    private fun position(bot: Player, seat: NyloScales.Role): Boolean {
        heading -= bot
        val due = nextCritical(bot, seat) ?: return false
        val here = room.real(bot.coords)
        val run = (chebyshev(here, due.tile) + 1) / 2
        val left = due.tick - room.t
        if (TRACING && seat.key == "G" && room.wavesSpawned < 13) println("nylopos ${members[0].first.username} t${room.t} w${room.wavesSpawned} next${room.nextWaveCheck} crit w${due.c.wave}#${due.c.attack} ${due.c.label} due${due.tick} at ${here.x - ROOM_X},${here.z - ROOM_Z} run$run left$left")
        if (left > run + CRITICAL_LEAD) return false
        heading[bot] = due
        return true
    }

    /** On the way to (or waiting on) the critical attack's tile. */
    private fun headFor(bot: Player) {
        val due = heading[bot] ?: return
        if (room.real(bot.coords) == due.tile) { walkingTo -= bot; return }
        if (bot.routeDestination.isEmpty() || walkingTo[bot] != due.tile) {
            bots.walk(bot, room.at(due.tile))
            walkingTo[bot] = due.tile
        }
    }

    private val walkingTo = HashMap<Player, CoordGrid>()
    private val decided = HashMap<Player, String>()

    /**
     * Which of Blert's slots [bot]'s next attack is: Blert counts a wave's attacks from 2 ticks before it spawns (the
     * prefires), so in the 2 ticks before a wave comes the next attack is that wave's.
     */
    private fun slot(bot: Player): Slot {
        val next = room.nextWaveCheck
        val coming = room.wavesSpawned < room.wavesTotal && next > room.t && next - room.t <= PREFIRE_TICKS && room.roomAlive < room.cap
        val from = (if (coming) next else room.waveSpawnedAt) - PREFIRE_TICKS
        return Slot(if (coming) room.wavesSpawned + 1 else room.wavesSpawned, swings[bot].orEmpty().count { it >= from })
    }

    /** Every nylocas someone can still hurt, lanes included: an area hit nulls any of the wrong colour it catches. */
    private var everyone: List<NyloSolo.Target> = emptyList()

    /** The lane each bot went to cover for the next wave (set by its choice, until it attacks). */
    private val posts = HashMap<Player, String>()

    /** The specs each bot gets once a room (the mage's Zorya's flow, the melee's Shield Bash) it has used. */
    private val specced = HashMap<Player, HashSet<Weapon>>()

    /** Bots whose choice this tick was a lane to cover: walking there, no prefire. */
    private val covering = HashSet<Player>()

    /**
     * Every weapon and target the bot could take, and each lane mouth of the next wave to cover, scored on
     * [NyloPolicy]'s weights; the best one over 0 goes, else a prefire.
     */
    private fun choose(bot: Player, seat: NyloScales.Role): Plan? {
        covering -= bot
        val here = room.real(bot.coords)
        val weights = policy.weights(seat.key, room.wavesSpawned)
        var post: Pair<String, CoordGrid>? = null
        var postScore = 0.0
        if (room.wavesSpawned < room.wavesTotal) {
            val next = room.incoming(1)
            val untilWave = room.nextWaveCheck - room.t
            val p = DoubleArray(NyloPolicy.POST_FEATURES.size)
            for (lane in LANES) {
                val spawns = next.filter { it.lane == lane }
                if (spawns.isEmpty()) continue
                val tile = postTile(seat, lane)
                p[0] = 1.0
                p[1] = untilWave / 4.0
                p[2] = spawns.count { it.style == seat.style }.toDouble()
                p[3] = spawns.size.toDouble()
                p[4] = spawns.count { it.big }.toDouble()
                p[5] = chebyshev(here, tile) / 5.0
                p[6] = posts.count { (other, l) -> other != bot && l == lane }.toDouble()
                p[7] = if (posts[bot] == lane) 1.0 else 0.0
                p[8] = room.wavesSpawned / room.wavesTotal.toDouble()
                p[9] = room.roomAlive / room.cap.toDouble()
                var score = 0.0
                for (i in p.indices) score += weights[NyloPolicy.POST_AT + i] * p[i]
                if (score > postScore) {
                    postScore = score
                    post = lane to tile
                }
            }
        }
        val attack = attack(bot, seat, here, weights)
        if (attack != null && (attack.followed || attack.score > postScore)) {
            posts -= bot
            return attack
        }
        val (lane, tile) = post ?: return null
        posts[bot] = lane
        covering += bot
        if (here != tile && bot.routeDestination.isEmpty()) bots.walk(bot, room.at(tile))
        return null
    }

    /** The tile a role covers a lane's mouth from: Blert's for the next wave if it's by that mouth, else the mouth. */
    private fun postTile(seat: NyloScales.Role, lane: String): CoordGrid {
        val mouth = MOUTHS.getValue(lane)
        val blert = seat.prefires.getOrNull(room.wavesSpawned)
        return if (blert != null && chebyshev(blert, mouth) <= PREFIRE_SLACK) blert else mouth
    }

    private fun attack(bot: Player, seat: NyloScales.Role, here: CoordGrid, weights: DoubleArray): Plan? {
        val wanted = everyone.filter { bot !in it.nulledBy && !it.doomed }
        if (wanted.isEmpty()) return null
        val cleanup = room.wavesSpawned >= room.wavesTotal
        val untilCheck = room.nextWaveCheck - room.t
        val cap = room.cap
        val count = room.roomAlive
        val standing = everyone.count { room.lifeLeft(it) > untilCheck }
        val pressure = if (cleanup) 0.0 else (standing - cap + 1).coerceAtLeast(0) / 4.0
        val ends = everyone.map { room.lifeLeft(it) + if (it.big) LIFE else 0 }.sorted()
        val latest = ends.last()
        val medEnd = ends[ends.size / 2]
        val late = room.wavesSpawned >= LATE_FROM
        val f = DoubleArray(NyloPolicy.FEATURES.size)
        val slot = slot(bot)
        val trend = NyloSequences.trend(members.size, seat.key, slot.wave, slot.attack)
        var best: Plan? = null
        var followed: Plan? = null
        for (weapon in seat.kit) {
            if (weapon == Weapon.Dinh && bot.vars["varp.sa_energy"] < DINH_ENERGY) continue
            if (weapon == Weapon.Claws && bot.vars["varp.sa_energy"] < CLAW_ENERGY) continue
            if (weapon == Weapon.TomeSpec && bot.vars["varp.sa_energy"] < TOME_ENERGY) continue
            if (weapon in ONCE && weapon in specced[bot].orEmpty()) continue
            if (weapon == Weapon.Chins && chinsLeft(bot) <= 0) continue
            for (target in wanted) {
                if (target.style != weapon.hits) continue
                if (weapon.range <= 1 && !meleeReach(target)) continue
                if (weapon == Weapon.Scythe && loneSmall(target)) continue
                val victims = victims(weapon, target, wanted, here)
                val nulls = nulled(bot, weapon, target, here)
                if (nulls.any { n -> members.all { (m, _) -> m === bot || m in n.nulledBy } }) continue
                val life = room.lifeLeft(target)
                val gone = life + if (target.big) LIFE else 0
                f.fill(0.0)
                f[0] = 1.0
                f[1] = if (target.style == seat.style) 1.0 else 0.0
                f[2] = victims.size.toDouble()
                f[3] = victims.count { it.big }.toDouble()
                f[4] = nulls.size.toDouble()
                f[5] = if (target.big) 1.0 else 0.0
                f[6] = if (target.aggro) 1.0 else 0.0
                f[7] = if (target.onPillar) 1.0 else 0.0
                f[8] = (life / LIFE.toDouble()).coerceIn(0.0, 1.0)
                f[9] = (dist(here, room.real(target.npc.coords), size(target)) - weapon.range).coerceAtLeast(0) / 2.0
                f[10] = if (wearing(bot, seat.gear(weapon))) 0.0 else 1.0
                f[11] = if (current(bot) == target.npc) 1.0 else 0.0
                f[12] = pressure
                f[13] = if (pressure > 0 && life > untilCheck) 1.0 else 0.0
                f[14] = if (cleanup) 1.0 else 0.0
                f[15] = if (cleanup) gone / LIFE.toDouble() else 0.0
                f[16] = weapon.speed / 5.0
                f[17] = victims.sumOf { policy.killP(weapon, it.big, it.npc.hitpoints - it.pending) }
                f[18] = if (overlaps(room.real(target.npc.coords), size(target), STAND_X.first, STAND_Z.first, STAND_X.last, STAND_Z.last)) 0.0 else 1.0
                f[19] = if (target.pending > 0) 1.0 else 0.0
                f[20] = if (target.big && untilCheck <= SPLIT_CHECK_TICKS && count + 1 >= cap && !cleanup) 1.0 else 0.0
                f[21] = target.wave / room.wavesTotal.toDouble()
                f[22] = if (room.t - target.born < YOUNG_TICKS) 1.0 else 0.0
                f[23] = if (target.spawnTile == null) 1.0 else 0.0
                f[24] = count / cap.toDouble()
                f[25] = if (cleanup && gone >= latest - LAST_SLACK) 1.0 else 0.0
                f[26] = if (target.big && target.wave >= LATE_FROM) 1.0 else 0.0
                f[27] = ends.count { it > gone } / ends.size.toDouble()
                f[28] = (gone - medEnd) / LIFE.toDouble()
                f[29] = f[1] * f[17]
                f[30] = if (late) 1.0 else 0.0
                f[31] = if (cleanup && target.big) 1.0 else 0.0
                f[32] = if (target.aggro && late) 1.0 else 0.0
                f[33] = target.nulledBy.count { it != bot } / (members.size - 1).coerceAtLeast(1).toDouble()
                f[34] = ((room.wavesSpawned - target.wave) / OLD_WAVES).coerceIn(0.0, 2.0)
                f[35] = if (room.wavesSpawned >= END_FROM) f[34] else 0.0
                f[36] = if (weapon == Weapon.Tome && bot.vars[FLOW_STACKS] > 0) 1.0 else 0.0
                if (weapon == Weapon.Chins && slot.wave !in LATE_CHIN_WAVES && NyloScales.chinWaves(members.size)?.contains(slot.wave) == false) continue
                val label = target.seqLabel(slot.wave)
                if (!(label == trend && sequenced(bot, seat, slot)) && !fits(bot, weapon, target)) continue
                f[37] = NyloSequences.share(members.size, seat.key, slot.wave, slot.attack, label)
                var score = weights[NyloPolicy.FEATURES.size + weapon.ordinal]
                for (i in f.indices) score += weights[i] * f[i]
                if (score > (best?.score ?: 0.0)) best = Plan(weapon, target, victims, score)
                if (label == trend && sequenced(bot, seat, slot) && score > (followed?.score ?: Double.NEGATIVE_INFINITY)) followed = Plan(weapon, target, victims, score, followed = true)
            }
        }
        return followed ?: best
    }

    private fun victims(weapon: Weapon, target: NyloSolo.Target, wanted: List<NyloSolo.Target>, from: CoordGrid): List<NyloSolo.Target> {
        val at = room.real(target.npc.coords)
        return when (weapon.area) {
            Area.Single -> listOf(target)
            Area.Scythe -> listOf(target) + arc(at, from).let { tiles -> wanted.filter { o -> o !== target && o.style == 'M' && tiles.any { overlaps(room.real(o.npc.coords), size(o), it.x, it.z, it.x, it.z) } } }
            Area.Bash -> listOf(target) + wanted.filter { it !== target && it.style == 'M' && dist(from, room.real(it.npc.coords), size(it)) <= BASH_RADIUS }.take(BASH_MAX - 1)
            Area.Square -> wanted.filter { it.style == weapon.hits && overlaps(room.real(it.npc.coords), size(it), at.x - 1, at.z - 1, at.x + size(target), at.z + size(target)) }.take(AREA_MAX)
            Area.Line -> {
                val dx = Integer.signum(at.x - from.x)
                val dz = if (dx != 0) 0 else Integer.signum(at.z - from.z)
                val tiles = (0 until LINE_TILES).map { CoordGrid(at.x + dx * it, at.z + dz * it, 0) }
                wanted.filter { o -> o.style == 'M' && tiles.any { overlaps(room.real(o.npc.coords), size(o), it.x, it.z, it.x, it.z) } }.take(LINE_TILES)
            }
        }
    }

    /** A small nylo with none beside it while another melee one is up: Blert's scythe goes there only by mistake. */
    private fun loneSmall(target: NyloSolo.Target): Boolean {
        if (target.big) return false
        val at = room.real(target.npc.coords)
        val beside = everyone.any { o ->
            val c = room.real(o.npc.coords)
            o !== target && at.x in c.x - 1..c.x + size(o) && at.z in c.z - 1..c.z + size(o)
        }
        return !beside && everyone.any { it !== target && it.style == 'M' }
    }

    /** The seat that carries chinchompas brings the party's budget for its size (NyloScales.chins). */
    private fun budgetChins(bot: Player) {
        val chin = NyloLoadout.CHINCHOMPAS.asRSCM(RSCMType.OBJ)
        val budget = NyloScales.chins(members.size)
        for (slot in 0 until bot.inv.size) {
            if (bot.inv[slot]?.id != chin) continue
            bot.inv[slot] = if (budget > 0) org.rsmod.game.inv.InvObj(NyloLoadout.CHINCHOMPAS, budget) else null
        }
    }

    private fun chinsLeft(bot: Player): Int {
        val chin = NyloLoadout.CHINCHOMPAS.asRSCM(RSCMType.OBJ)
        return bot.inv.filterNotNull().filter { it.id == chin }.sumOf { it.count } + (bot.worn[Wearpos.RightHand.slot]?.takeIf { it.id == chin }?.count ?: 0)
    }

    /** The wrong-coloured nylocas an attack would also catch: each one this bot nulls is one it can't hurt again. */
    private fun nulled(bot: Player, weapon: Weapon, target: NyloSolo.Target, from: CoordGrid): List<NyloSolo.Target> {
        val at = room.real(target.npc.coords)
        val others = everyone.filter { it !== target && it.style != weapon.hits && bot !in it.nulledBy && !it.doomed }
        return when (weapon.area) {
            Area.Single -> emptyList()
            Area.Bash -> others.filter { dist(from, room.real(it.npc.coords), size(it)) <= BASH_RADIUS }
            Area.Square -> others.filter { overlaps(room.real(it.npc.coords), size(it), at.x - 1, at.z - 1, at.x + size(target), at.z + size(target)) }
            Area.Line, Area.Scythe -> {
                if (weapon.area == Area.Scythe && target.big) return emptyList()
                val dx = Integer.signum(at.x - from.x)
                val dz = Integer.signum(at.z - from.z)
                val tiles =
                    if (weapon.area == Area.Line) (1 until LINE_TILES).map { CoordGrid(at.x + dx * it, at.z + if (dx != 0) 0 else dz * it, 0) }
                    else arc(at, from)
                others.filter { o -> tiles.any { overlaps(room.real(o.npc.coords), size(o), it.x, it.z, it.x, it.z) } }
            }
        }
    }

    /** A scythe's two side tiles across the swing at [at], swung from [from]. */
    private fun arc(at: CoordGrid, from: CoordGrid): List<CoordGrid> {
        val dx = Integer.signum(at.x - from.x)
        val dz = Integer.signum(at.z - from.z)
        return listOf(CoordGrid(at.x + dz, at.z + dx, 0), CoordGrid(at.x - dz, at.z - dx, 0))
    }

    /**
     * Nothing to hit: get to the lane the next wave brings this bot the most to do at (its own colour above all), on the
     * tile Blert's fastest trios stand on for that wave when it's at that lane's mouth.
     */
    private fun prefire(bot: Player, seat: NyloScales.Role) {
        val lane = nextLane(seat) ?: return
        val tile = postTile(seat, lane)
        if (room.real(bot.coords) != tile && bot.routeDestination.isEmpty()) bots.walk(bot, room.at(tile))
    }

    /** The lane whose part of the next wave is worth most to [seat] (null: no waves left). */
    private fun nextLane(seat: NyloScales.Role): String? {
        val next = room.incoming(1)
        if (next.isEmpty()) return null
        return next.groupBy { it.lane }.maxByOrNull { (_, spawns) -> spawns.sumOf { (if (it.style == seat.style) OWN_LANE_WORTH else 1.0) * if (it.big) BIG_LANE_WORTH else 1.0 } }?.key
    }

    private fun chebyshev(a: CoordGrid, b: CoordGrid): Int = max(kotlin.math.abs(a.x - b.x), kotlin.math.abs(a.z - b.z))

    /** Players stand only on the room's middle (the lanes are theirs), so melee reaches what touches its edge. */
    private fun meleeReach(t: NyloSolo.Target): Boolean {
        val at = room.real(t.npc.coords)
        return overlaps(at, size(t), STAND_X.first - 1, STAND_Z.first - 1, STAND_X.last + 1, STAND_Z.last + 1)
    }

    /** Protect from the style of the nearest aggressive nylocas coming for this bot (the closest player is its target). */
    private fun guard(bot: Player) {
        val here = room.real(bot.coords)
        val near = everyone.filter { it.aggro && targetOf(it) === bot }.minByOrNull { dist(here, room.real(it.npc.coords), size(it)) } ?: return
        val prayer = PROTECT.getValue(near.style)
        if (bot.vars[prayer] != 1) bots.pray(bot, prayer)
    }

    private fun targetOf(t: NyloSolo.Target): Player? {
        val at = room.real(t.npc.coords)
        return members.map { it.first }.filter { it.isSlotAssigned }.minByOrNull { chebyshev(room.real(it.coords), at) }
    }

    /* ---- doing it */

    private fun act(bot: Player, seat: NyloScales.Role, plan: Plan) {
        if (TRACING) {
            val at = slot(bot)
            val me = room.real(bot.coords)
            decided[bot] = "${seat.key} ${at.wave} ${at.attack} ${plan.target.seqLabel(at.wave)} ${plan.weapon} ${room.t - room.waveSpawnedAt} ${me.x - ROOM_X},${me.z - ROOM_Z}${if (plan.followed) " followed" else ""}"
        }
        val gear = seat.gear(plan.weapon)
        for ((slot, obj) in gear.worn) {
            val id = obj.asRSCM(RSCMType.OBJ)
            if (bot.worn[slot.slot]?.id != id) bots.equip(bot, slot.slot, id)
        }
        if (seat.style == 'G' && gear.worn.none { it.first == Wearpos.Ring }) {
            val ring = NyloLoadout.LIGHTBEARER.asRSCM(RSCMType.OBJ)
            if (bot.worn[Wearpos.Ring.slot]?.id != ring) bots.equip(bot, Wearpos.Ring.slot, ring)
        }
        if (plan.weapon != Weapon.Barrage) VarPlayerIntMapSetter.set(bot, "varp.com_mode", plan.weapon.stance)
        if (plan.weapon == Weapon.Dinh || plan.weapon == Weapon.Claws || plan.weapon == Weapon.TomeSpec) VarPlayerIntMapSetter.set(bot, "varp.sa_attack", 1)
        if (plan.weapon in ONCE) specced.getOrPut(bot) { HashSet() } += plan.weapon
        val npc = plan.target.npc
        if (current(bot) == npc && plan.weapon != Weapon.Barrage) return
        if (plan.weapon == Weapon.Barrage) bots.cast(bot, npc, barrage) else bots.attack(bot, npc)
    }

    private fun current(bot: Player): Npc? = (bot.interaction as? InteractionNpc)?.target

    private fun swingTrace(bot: Player, seat: NyloScales.Role) {
        val target = everyone.firstOrNull { it.npc === current(bot) } ?: return
        val weapon = Weapon.entries.firstOrNull { wearing(bot, seat.gear(it)) }?.name?.lowercase() ?: "?"
        val at = slot(bot)
        println("nyloswing ${members[0].first.username} ${decided[bot] ?: "?"}")
    }

    private fun wearing(bot: Player, set: GearSet): Boolean = set.worn.all { (slot, obj) -> bot.worn[slot.slot]?.id == obj.asRSCM(RSCMType.OBJ) }

    private fun size(t: NyloSolo.Target): Int = if (t.big) 2 else 1

    private fun overlaps(at: CoordGrid, size: Int, x0: Int, z0: Int, x1: Int, z1: Int): Boolean =
        at.x <= x1 && at.x + size - 1 >= x0 && at.z <= z1 && at.z + size - 1 >= z0

    private fun dist(a: CoordGrid, b: CoordGrid, size: Int): Int =
        max(max(b.x - a.x, a.x - (b.x + size - 1)).coerceAtLeast(0), max(b.z - a.z, a.z - (b.z + size - 1)).coerceAtLeast(0)) +
            if (a.x in b.x until b.x + size && a.z in b.z until b.z + size) 1 else 0

    private companion object {
        const val AREA_MAX = 9
        const val SPLIT_CHECK_TICKS = 11
        const val YOUNG_TICKS = 14
        const val LAST_SLACK = 2
        const val LATE_FROM = 26
        const val END_FROM = 28
        const val OLD_WAVES = 5.0
        const val OWN_LANE_WORTH = 4.607
        const val BIG_LANE_WORTH = 1.706
        val LANES = listOf("W", "S", "E")

        val PROTECT = mapOf('M' to "varbit.prayer_protectfrommelee", 'R' to "varbit.prayer_protectfrommissiles", 'G' to "varbit.prayer_protectfrommagic")
        const val LINE_TILES = 3
        const val LIFE = 52
        val TRACING = System.getenv("TOB_TRIO_TRACE") != null
        const val TRACE_FROM = 20
        const val SWINGS_KEPT = 16
        const val PREFIRE_TICKS = 2
        const val CRITICAL_LEAD = 2
        val LATE_CHIN_WAVES = 25..30
        const val ROOM_X = 3264
        const val ROOM_Z = 4224
        const val PREFIRE_SLACK = 3
        val MOUTHS = mapOf("W" to CoordGrid(3290, 4248, 0), "E" to CoordGrid(3301, 4248, 0), "S" to CoordGrid(3295, 4243, 0))
        const val BASH_RADIUS = 5
        const val BASH_MAX = 10
        const val DINH_ENERGY = 500
        const val CLAW_ENERGY = 500
        const val TOME_ENERGY = 500
        val ONCE = setOf(Weapon.Dinh, Weapon.TomeSpec)
        const val DEATH_CHARGE = "component.magic_spellbook:death_charge"
        const val DEATH_CHARGES = 2
        const val DC_ACTIVE = "varbit.arceuus_death_charge_active"
        const val DC_COOLDOWN = "varbit.arceuus_death_charge_cooldown"
        const val FLOW_STACKS = "varp.zoryas_tome_stacks"
        const val AYAK_CHARGES = "varobj.charges_65535"
        const val AYAK_CHARGE_COUNT = 20_000
        private val CHARGES = ObjChargeManager()
        val STAND_X = 3290..3301
        val STAND_Z = 4243..4254
    }
}
