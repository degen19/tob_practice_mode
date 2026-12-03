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
import kotlin.math.exp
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

    /** Solo bots take the room's hits for real and eat (Blert's solos do); in a team nobody should need to. */
    override val keepsHp: Boolean
        get() = members.size <= SURVIVE_SIZE

    /** Each member's role for the party's size, seat by seat (people's seats too: the bots plan around them). */
    private val seats: Map<Player, NyloScales.Role> =
        NyloScales.roles(members.size).let { roles -> members.mapIndexed { i, (player, _) -> player to roles[i] }.toMap() }

    /** The ranger and melee walk in with an upgraded Death Charge up; the mage with her Lightbearer on. */
    override fun prepare(bot: Player) {
        val seat = seats[bot] ?: return
        chargeAyak(bot)
        if (members.size <= SURVIVE_SIZE) packFood(bot)
        if (seat.style == 'G') {
            bots.equip(bot, Wearpos.Ring.slot, NyloLoadout.LIGHTBEARER.asRSCM(RSCMType.OBJ))
            return
        }
        VarPlayerIntMapSetter.set(bot, "varbit.death_charge_scroll_used", 1)
        VarPlayerIntMapSetter.set(bot, "varbit.death_charge_charges", DEATH_CHARGES)
        VarPlayerIntMapSetter.set(bot, DC_ACTIVE, 1)
    }

    /** Food in the pack's free slots: Blert's solos eat about 4-9 times a room, duos about twice. */
    /** Food in the free slots, leaving one empty: a two-handed switch (tome, scythe) puts the worn shield there. */
    private fun packFood(bot: Player) {
        val free = (0 until bot.inv.size).count { bot.inv[it] == null }
        var left = minOf(if (members.size == 1) SOLO_FOOD else DUO_FOOD, free - 1)
        for (slot in 0 until bot.inv.size) {
            if (left == 0) break
            if (bot.inv[slot] == null) {
                bot.inv[slot] = org.rsmod.game.inv.InvObj(FOOD)
                left--
            }
        }
    }

    /** Eat below [EAT_AT] with food left, no more than once per [EAT_GAP] ticks. */
    private fun eat(bot: Player): Boolean {
        if (bot.hitpoints > EAT_AT || room.t - (ate[bot] ?: Int.MIN_VALUE / 2) < EAT_GAP) return false
        // between swings, so the food's delay runs under the weapon's cooldown; straight away only when it's dangerous
        if (EAT_TIMED && bot.hitpoints > EAT_NOW && bot.actionDelay - clock.cycle < EAT_DELAY) return false
        if (!bots.useItem(bot, FOOD_ID)) return false
        ate[bot] = room.t
        if (TRACING) println("nyloeat ${members[0].first.username} ${bot.username} t${room.t} hp ${bot.hitpoints}")
        return true
    }

    private val ate = HashMap<Player, Int>()
    private val lowest = HashMap<Player, Int>()
    private val reported = HashSet<Player>()

    /** Off any tile beside a nylocas about to go off (it hurts whoever is next to it): the nearest stand tile clear of them all. */
    private fun dodge(bot: Player): Boolean {
        val here = room.real(bot.coords)
        val fuses = everyone.filter { room.lifeLeft(it) in 0..FUSE }
        if (fuses.none { dist(here, room.real(it.npc.coords), size(it)) <= 1 }) return false
        var best: CoordGrid? = null
        var bestD = Int.MAX_VALUE
        for (x in STAND_X) for (z in STAND_Z) {
            val c = CoordGrid(x, z, here.level)
            if (fuses.any { dist(c, room.real(it.npc.coords), size(it)) <= 1 }) continue
            val d = chebyshev(here, c)
            if (d < bestD) { bestD = d; best = c }
        }
        val dest = best ?: return false
        bots.walk(bot, room.at(dest))
        if (TRACING) println("nylododge ${members[0].first.username} ${bot.username} t${room.t}")
        return true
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
        Blowpipe(NyloLoadout.BLOWPIPE, 'R', 2, 5, Area.Single, 1),
    }

    enum class Area { Single, Square, Line, Scythe, Bash }

    /**
     * How likely a Blert player is to Dinh's from [here] right now (NyloScales' logistic model): the melee nylos in the
     * bash, how many are bigs and how fresh, what's within reach, the live count against the cap, where the room is in its
     * 4-tick check cycle, and how far through the waves it is.
     */
    private fun dinhChance(here: CoordGrid): Double {
        val w = NyloScales.dinhWeights(members.size)
        val live = everyone.filter { it.npc.hitpoints > 0 }
        val bash = live.filter { it.style == 'M' && dist(here, room.real(it.npc.coords), size(it)) <= BASH_RADIUS }
        val near = bash.filter { dist(here, room.real(it.npc.coords), size(it)) <= DINH_REACH }
        val bigs = bash.filter { it.big }
        val smalls = bash.filter { !it.big }
        val cleanup = room.wavesSpawned >= room.wavesTotal
        val cycle = if (cleanup) -1 else (room.t - room.waveSpawnedAt).mod(4)
        val features = mapOf(
            "bias" to 1.0,
            "mid" to if (room.wavesSpawned in 10..19) 1.0 else 0.0,
            "late" to if (room.wavesSpawned in 20..30) 1.0 else 0.0,
            "bigs" to bigs.size.toDouble(),
            "freshBigs" to bigs.count { room.t - it.born <= BASH_FRESH }.toDouble(),
            "twoBigs" to if (bigs.size >= 2) 1.0 else 0.0,
            "smalls" to smalls.size.toDouble(),
            "freshSmalls" to smalls.count { room.t - it.born <= BASH_FRESH }.toDouble(),
            "bigAdj" to near.count { it.big }.toDouble(),
            "adj" to near.size.toDouble(),
            "oldBig" to if (bigs.isEmpty()) 0.0 else minOf(bigs.minOf { room.t - it.born }, OLD_BIG).toDouble() / OLD_BIG,
            "meleeHp" to bash.sumOf { it.npc.hitpoints } / 10.0,
            "others" to (live.size - bash.size).toDouble(),
            "over" to (live.size - room.cap).toDouble(),
            "cyc0" to if (cycle == 0) 1.0 else 0.0,
            "cyc1" to if (cycle == 1) 1.0 else 0.0,
            "cyc2" to if (cycle == 2) 1.0 else 0.0,
            "cyc3" to if (cycle == 3) 1.0 else 0.0,
            "cleanup" to if (cleanup) 1.0 else 0.0,
            "trio" to if (members.size == 3) 1.0 else 0.0,
        )
        val z = features.entries.sumOf { (name, value) -> (w[name] ?: 0.0) * value }
        return 1.0 / (1.0 + exp(-z))
    }

    private class Plan(val weapon: Weapon, val target: NyloSolo.Target, val victims: List<NyloSolo.Target>, val score: Double, val followed: Boolean = false)

    override fun tick() {
        val now = clock.cycle
        everyone = room.targets()
        countDeaths()
        decideLeaves()
        if (TRACING && planner && room.wavesSpawned < room.wavesTotal) {
            val f = finishBy(projectChecks().filter { it.wave <= room.wavesTotal })
            if (f != lastFinish && room.t % 4 == 0) { println("nylotarget ${members[0].first.username} t${room.t} w${room.wavesSpawned} stalls ${room.stalls} finish $f"); lastFinish = f }
        }
        val wasPlanned = planned
        planned = plan()
        if (TRACING && planned != wasPlanned) println("nyloplan ${members[0].first.username} t${room.t} w${room.wavesSpawned} $planned count ${room.roomAlive}/${room.cap} rate ${"%.2f".format(killRate())} bigs ${everyone.count { it.big && !it.aggro }}")
        val was = scripted
        scripted = onScript()
        if (TRACING && was != scripted) println("nyloscript ${members[0].first.username} t${room.t} w${room.wavesSpawned} ${if (scripted) "on" else "off"} count ${room.roomAlive}/${room.cap}")
        if (TRACING && room.wavesSpawned >= TRACE_FROM && room.bossTick < 0 && room.t % 2 == 0) {
            println("nylo ${members[0].first.username} t${room.t} alive " + everyone.joinToString(" ") { "w${it.wave}${if (it.big) "B" else ""}${it.style}:${it.npc.hitpoints}/${room.lifeLeft(it)}${if (it.nulledBy.isNotEmpty()) "n" + it.nulledBy.joinToString("") { p -> p.username.take(2) } else ""}${if (it.doomed) "d" else ""}${if (it.onPillar) "p" + room.real(it.npc.coords).let { c -> "@${c.x},${c.z}" } + if (meleeReach(it)) "+" else "-" else ""}" })
        }
        if (TRACING && room.bossTick >= 0 && !missesReported) {
            missesReported = true
            for ((bot, _) in members) { val seat = seats[bot] ?: continue; for ((k, v) in lost[bot].orEmpty()) println("nylolost ${members[0].first.username} ${seat.key} $k $v") }
            for ((bot, _) in members) { val seat = seats[bot] ?: continue; for (c in NyloSequences.critical(members.size, seat.key)) if (c.attack < 0 && "${c.wave}|${c.label}" !in done[bot].orEmpty()) println("nylokeyedmiss ${members[0].first.username} ${seat.key} ${c.wave} ${c.label}") }
        }
        for ((bot, _) in members) {
            if (!bot.isSlotAssigned || bot.hitpoints <= 0 || bot !in bots.all) continue
            val seat = seats.getValue(bot)
            if (seat.key == IDLE_SEAT) continue
            if (bot.actionDelay != lastDelay[bot]) {
                lastDelay[bot] = bot.actionDelay
                if (bot.actionDelay > now) {
                    val ticks = swings.getOrPut(bot) { ArrayDeque() }
                    ticks.addLast(room.t - 1)
                    if (ticks.size > SWINGS_KEPT) ticks.removeFirst()
                    if (TRACING) swingTrace(bot, seat)
                }
            }
            if (members.size <= SURVIVE_SIZE) {
                lowest[bot] = minOf(lowest[bot] ?: bot.hitpoints, bot.hitpoints)
                if (TRACING && room.bossTick >= 0 && reported.add(bot)) println("nylosurvive ${members[0].first.username} ${bot.username} lowest ${lowest[bot]} eats ${(if (members.size == 1) SOLO_FOOD else DUO_FOOD) - (0 until bot.inv.size).count { bot.inv[it]?.id == FOOD_ID }} hp ${bot.hitpoints}")
                if (GUARD_ALWAYS) guard(bot)
                if (dodge(bot)) continue
                eat(bot)
            }
            val holding = position(bot, seat)
            if (TRACING && room.wavesSpawned > 0 && bot.actionDelay < now) {
                val k = heading[bot]?.let { "${it.c.wave}|${it.c.label}" } ?: if (room.wavesSpawned >= room.wavesTotal) "cleanup" else "fill"
                lost.getOrPut(bot) { HashMap() }.merge(k, 1, Int::plus)
            }
            if (bot.actionDelay > now + 1) {
                if (holding) headFor(bot) else approach(bot, seat)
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

    /** On cooldown, walk into range of what it would attack next, so the walk costs no attack ticks. */
    private fun approach(bot: Player, seat: NyloScales.Role) {
        val here = room.real(bot.coords)
        val plan = attack(bot, seat, here, policy.weights(seat.key, room.wavesSpawned), freeWalk = RUN_TILES * (bot.actionDelay - clock.cycle - 1)) ?: return
        if (dist(here, room.real(plan.target.npc.coords), size(plan.target)) > plan.weapon.range) act(bot, seat, plan)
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
        tomeDue(bot, seat)?.let { return it }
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
            if (c.attack >= 0 && c.wave == at.wave && c.attack < at.attack) continue
            if (c.attack < 0 && "${c.wave}|${c.label}" in done[bot].orEmpty()) continue
            val tick = spawn + c.at
            if (tick < room.t - 1) continue
            return Due(c, tick, CoordGrid(ROOM_X + c.x, ROOM_Z + c.z, 0))
        }
        return null
    }

    /** Blert's tome special for this party, if the bots play it. */
    private val tomePlan: NyloScales.TomeSpec?
        get() = NyloScales.tomeSpec(members.size)?.takeIf { TOME_SPECS && org.rsmod.api.player.PracticeSettings.nyloBotTomeSpec }

    /** [bot]'s tome special still to throw: the party's plan is its seat's and it hasn't specced yet. */
    private fun tomeOwed(bot: Player, seat: NyloScales.Role): NyloScales.TomeSpec? =
        tomePlan?.takeIf { it.seat == seat.key && Weapon.TomeSpec !in specced[bot].orEmpty() && Weapon.TomeSpec in seat.kit }

    /** The tome special as a critical attack: due [NyloScales.TomeSpec.age] ticks after its big spawns, on Blert's tile. */
    private fun tomeDue(bot: Player, seat: NyloScales.Role): Due? {
        val plan = tomeOwed(bot, seat) ?: return null
        val spawn = when (plan.wave) {
            room.wavesSpawned -> room.waveSpawnedAt
            room.wavesSpawned + 1 -> room.nextWaveCheck
            else -> return null
        }
        if (plan.wave == room.wavesSpawned && tomeTarget(plan) == null) return null
        val tick = spawn + plan.age
        if (tick < room.t - TOME_LATE) return null
        return Due(NyloSequences.Critical(plan.wave, -1, TOME_LABEL, plan.age, plan.x, plan.z), tick, CoordGrid(ROOM_X + plan.x, ROOM_Z + plan.z, 0))
    }

    private fun tomeTarget(plan: NyloScales.TomeSpec): NyloSolo.Target? =
        everyone.firstOrNull { it.big && it.wave == plan.wave && it.lane == plan.lane && !it.doomed }

    /** Blert's critical attacks [bot] has made, by wave and target (the ones keyed by target). */
    private val done = HashMap<Player, MutableSet<String>>()

    /**
     * The target-keyed critical attack [target] is for [bot] now: its wave is this one or the next, it's not done, and
     * it's due within [FOLLOW_EARLY] ticks (or overdue by no more than [FOLLOW_LATE]).
     */
    private fun keyedFor(bot: Player, seat: NyloScales.Role, target: NyloSolo.Target): NyloSequences.Critical? {
        for (c in NyloSequences.critical(members.size, seat.key)) {
            if (c.attack >= 0) continue
            val spawn = when (c.wave) {
                room.wavesSpawned -> room.waveSpawnedAt
                room.wavesSpawned + 1 -> room.nextWaveCheck
                else -> continue
            }
            val due = spawn + c.at
            if (room.t < due - FOLLOW_EARLY || room.t > due + FOLLOW_LATE) continue
            if ("${c.wave}|${c.label}" in done[bot].orEmpty()) continue
            if (target.seqLabel(c.wave) != c.label) continue
            // a prefire on a big is the planner's call: one it wants held to split later waits
            if (PLANNER_GATE && target.big && !target.aggro && !popNow(target)) continue
            return c
        }
        return null
    }

    /** A teammate is already on [t] with a weapon that should kill it. */
    private fun claimedByOther(bot: Player, t: NyloSolo.Target): Boolean {
        for ((other, _) in members) {
            if (other === bot || current(other) !== t.npc) continue
            val seat = seats[other] ?: continue
            val weapon = Weapon.entries.firstOrNull { wearing(other, seat.gear(it)) } ?: continue
            if (weapon.hits == t.style && policy.killP(weapon, t.big, t.npc.hitpoints - t.pending) >= claimKill) return true
        }
        return false
    }

    /** [t] is a teammate's scheduled attack, due within [RESERVE] ticks. */
    private fun reservedForOther(bot: Player, t: NyloSolo.Target): Boolean {
        for ((other, _) in members) {
            if (other === bot) continue
            val seat = seats[other] ?: continue
            for (c in NyloSequences.critical(members.size, seat.key)) {
                if (c.attack >= 0 || "${c.wave}|${c.label}" in done[other].orEmpty()) continue
                val spawn = when (c.wave) {
                    room.wavesSpawned -> room.waveSpawnedAt
                    room.wavesSpawned + 1 -> room.nextWaveCheck
                    else -> continue
                }
                val due = spawn + c.at
                if (room.t in due - RESERVE..due + FOLLOW_LATE && t.seqLabel(c.wave) == c.label) return true
            }
        }
        return false
    }

    /** Whether [bot] can swing [weapon] now: it's in the seat's kit, with chins left and the energy for a special. */
    private fun usable(bot: Player, seat: NyloScales.Role, weapon: Weapon): Boolean =
        weapon in seat.kit &&
            (weapon != Weapon.Chins || chinsLeft(bot) > 0) &&
            (weapon != Weapon.Claws || bot.vars["varp.sa_energy"] >= CLAW_ENERGY) &&
            (weapon != Weapon.Dinh || bot.vars["varp.sa_energy"] >= DINH_ENERGY)

    private var missesReported = false
    private val lost = HashMap<Player, HashMap<String, Int>>()

    private val keyedPlan = HashMap<Player, Pair<NyloSequences.Critical, NyloSolo.Target>>()

    /** Whether [bot]'s next attack is one of Blert's critical ones (played as Blert's teams play it). */
    private fun sequenced(bot: Player, seat: NyloScales.Role, slot: Slot): Boolean =
        NyloSequences.critical(members.size, seat.key).any { it.wave == slot.wave && it.attack == slot.attack }

    private enum class Planned { Hold, Pop, Either }

    /** What the next few wave checks want done with the bigs, from [plan]. */
    private var planned = Planned.Either

    private val deaths = ArrayDeque<Int>()
    private var lastKeys: Set<String> = emptySet()

    private fun countDeaths() {
        val keys = everyone.mapTo(HashSet()) { it.key }
        for (k in lastKeys) if (k !in keys) deaths.addLast(room.t)
        lastKeys = keys
        while (deaths.isNotEmpty() && deaths.first() < room.t - RATE_WINDOW) deaths.removeFirst()
    }

    /** Nylocas the crew has been clearing a tick, over the last [RATE_WINDOW] ticks. */
    private fun killRate(): Double =
        if (room.wavesSpawned < RATE_FROM_WAVE) START_RATE * members.size
        else deaths.size.toDouble() / RATE_WINDOW

    /**
     * Plays a few waves ahead, as players who know the waves do. The room's count at each of the next [LOOKAHEAD]
     * wave checks is the count now, plus what spawns before it, less what the crew clears at its recent rate. A big
     * popped now puts its two splits in from [SPLIT_DELAY] ticks on, one more than the big: hold the bigs when that
     * one would put a check that's under the cap at it, and pop them while every check after the splits land has
     * [POP_ROOM] to spare. Never from wave [HOLD_UNTIL]: their splits would land in the cleanup.
     */
    private fun plan(): Planned {
        if (!planner || room.wavesSpawned >= HOLD_UNTIL || SLOTS) return Planned.Either
        val rate = killRate()
        var arriving = 0
        var roomy = true
        for ((at, spawns) in room.incoming(LOOKAHEAD).groupBy { it.at }.toSortedMap()) {
            val limit = room.capFor(spawns[0].wave)
            val without = room.roomAlive + arriving - (rate * (at - room.t)).toInt()
            if (at - room.t > SPLIT_DELAY) {
                if (without < limit && without + 1 >= limit) return Planned.Hold
                if (without + 1 + POP_ROOM > limit) roomy = false
            }
            arriving += spawns.size
        }
        return if (roomy && (POP_EAGER ?: (members.size in EAGER_SIZES))) Planned.Pop else Planned.Either
    }

    /** The room count projected at each upcoming wave check: (tick, wave, count before its spawns, cap). */
    private class Check(val at: Int, val wave: Int, val count: Int, val cap: Int)

    private var checks: List<Check> = emptyList()
    private var checksAt = -1

    /**
     * The room's count at each wave check to the end of the waves, if no more bigs are popped early: each one starts
     * from the last, less what the crew clears at its recent rate in between (never below none), then takes its
     * spawns.
     */
    private fun projectChecks(): List<Check> {
        if (checksAt == room.t) return checks
        checksAt = room.t
        val rate = killRate()
        var count = room.roomAlive.toDouble()
        var prev = room.t
        val out = ArrayList<Check>()
        var late = 0
        for ((due, spawns) in room.incoming(FAR).groupBy { it.at }.toSortedMap()) {
            var at = due + late
            val cap = room.capFor(spawns[0].wave)
            count = (count - rate * (at - prev)).coerceAtLeast(0.0)
            // a check at the cap stalls the wave a cycle, and everything after it with it
            var stalls = 0
            while (count >= cap && stalls < MAX_STALLS) {
                at += STALL_TICKS
                late += STALL_TICKS
                count = (count - rate * STALL_TICKS).coerceAtLeast(0.0)
                stalls++
            }
            out += Check(at, spawns[0].wave, count.toInt(), cap)
            count += spawns.size
            prev = at
        }
        checks = out
        return out
    }

    /** When the last nylocas should be gone, as things stand: the projected wave 31 spawn plus this size's cleanup. */
    private fun finishBy(list: List<Check>): Int = (list.lastOrNull()?.at ?: room.t) + CLEANUP.getOrElse(members.size - 1) { CLEANUP.last() }

    private var lastFinish = -1

    private val popCache = HashMap<String, Boolean>()
    private var popCacheAt = -1

    /**
     * When to pop [big], as players who know the waves plan every big by where its splits will land: its two splits
     * put one more in the room at the first wave check after they come out. Popped now they come out in
     * [SPLIT_DELAY] ticks; held, any check up to its own split; left alone, the first check after it goes off (a wave
     * 15 big splitting after the wave 20 cap rise). Pop it now unless a later landing has more room to spare, and
     * never leave its own split for the cleanup.
     */
    private fun popNow(big: NyloSolo.Target): Boolean {
        if (!planner || room.wavesSpawned >= HOLD_UNTIL) return true
        if (popCacheAt != room.t) { popCache.clear(); popCacheAt = room.t }
        return popCache.getOrPut(big.key) {
            val list = projectChecks().filter { it.wave <= room.wavesTotal }
            val ownSplit = room.t + room.lifeLeft(big) + BOOM
            val first = list.indexOfFirst { it.at > room.t + SPLIT_DELAY }
            if (first < 0) return@getOrPut true
            val natural = list.indexOfFirst { it.at > ownSplit }.let {
                if (it >= 0) it
                // its own split comes after the last wave: leave it if its splits still go before the finish the
                // room is heading for anyway
                else return@getOrPut !(TARGET && ownSplit + SPLIT_CLEAR <= finishBy(list))
            }
            fun spare(i: Int) = list[i].cap - (list[i].count + 1)
            val now = spare(first)
            val best = (first..natural).maxOf { spare(it) }
            (now >= best || now >= POP_SPARE).also { if (!it && TRACING) println("nyloleave ${members[0].first.username} t${room.t} ${big.key} w${big.wave}${big.lane} now $now best $best natural ${list[natural].wave}") }
        }
    }

    /** Whether the room is going as Blert's teams' rooms do, so the crew plays their sequences (see [onScript]). */
    private var scripted = true

    private var stallsSeen = 0
    private var offUntilWave = 0

    /**
     * Off script, the crew drops Blert's sequences and plays the room as it stands: from a stall until the stalled
     * wave comes in, and whenever the next wave check looks like a stall (the room's count, less the kills the crew
     * can make before it, at the cap). Back on script once neither holds.
     */
    private fun onScript(): Boolean {
        if (room.stalls > stallsSeen) {
            stallsSeen = room.stalls
            offUntilWave = room.wavesSpawned + 1
        }
        if (room.wavesSpawned >= room.wavesTotal) return true
        if (room.wavesSpawned < offUntilWave) return false
        val until = room.nextWaveCheck - room.t
        return room.roomAlive - (SCRIPT_KILL_RATE * members.size * until).toInt() < room.cap
    }

    /** The critical attack each bot is heading for (within its run to the tile plus [CRITICAL_LEAD]), if any. */
    private val heading = HashMap<Player, Due>()

    /** What each bot last aimed at (a cast leaves no interaction behind to read it from). */
    private val aimed = HashMap<Player, Npc>()

    /**
     * A filler [bot] may throw while heading for a critical attack: from where it stands, with its cooldown and the run
     * on to the tile over before the critical one is due (Blert's players hit, step, hit).
     */
    private fun fits(bot: Player, weapon: Weapon, target: NyloSolo.Target): Boolean {
        val due = heading[bot] ?: return true
        val here = room.real(bot.coords)
        val at = room.real(target.npc.coords)
        val run = (chebyshev(here, due.tile) + 1) / 2
        // from here, then on to the tile
        if (dist(here, at, size(target)) <= weapon.range && room.t + weapon.speed + run <= due.tick + FIT_SLACK) return true
        // or on the tile first, as players wait on their prefire spot hitting what's in range of it
        return weapon.range > 1 && dist(due.tile, at, size(target)) <= weapon.range && room.t + run + weapon.speed <= due.tick + FIT_SLACK
    }

    /**
     * Head for the tile of [bot]'s next critical attack in time: once it's due within the run there (2 tiles a tick)
     * plus [CRITICAL_LEAD], walk (cooldown or not; walking costs no attack ticks) unless a filler that [fits] goes.
     * True while heading for one.
     */
    private fun position(bot: Player, seat: NyloScales.Role): Boolean {
        heading -= bot
        val due = nextCritical(bot, seat)?.takeIf { scripted || it.c.attack < 0 } ?: return false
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

    private val planner: Boolean get() = PLANNER_SET ?: (members.size !in NO_PLANNER_SIZES || room.wavesSpawned >= PLANNER_FROM)
    private val claimKill: Double get() = CLAIM_KILL_SET ?: CLAIM_KILL_BY_SIZE[members.size] ?: 0.75

    /** Wave nylocas this team leaves to run out, rolled once each against Blert's share for the room it came into ([NyloLeave]). */
    private val leaving = HashSet<String>()
    private val rolled = HashSet<String>()
    private val aliveAtSpawn = HashMap<Int, Int>()

    private fun decideLeaves() {
        if (!LEAVE) return
        if (room.wavesSpawned !in aliveAtSpawn) {
            aliveAtSpawn[room.wavesSpawned] = room.roomAlive
            if (TRACING) println("nylowavealive ${members[0].first.username} w${room.wavesSpawned} ${room.roomAlive}")
        }
        for (n in everyone) {
            if (n.spawnTile == null || !rolled.add(n.key)) continue
            val share = NyloLeave.share(members.size, n.key, n.wave, aliveAtSpawn[n.wave] ?: room.roomAlive, room.stalls)
            if (share > 0 && kotlin.random.Random.nextInt(100) < share) {
                leaving += n.key
                if (TRACING) println("nyloleaveit ${members[0].first.username} t${room.t} ${n.key} share $share alive ${aliveAtSpawn[n.wave]} stalls ${room.stalls}")
            }
        }
    }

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

    private fun attack(bot: Player, seat: NyloScales.Role, here: CoordGrid, weights: DoubleArray, freeWalk: Int = 0): Plan? {
        // a nylo left to run out would hold the room open past the last kill: take it once the rest are nearly done
        val endgame = ENDGAME && room.wavesSpawned >= room.wavesTotal && everyone.count { it.key !in leaving && it.npc.hitpoints > 0 } <= members.size
        val open = everyone.filter { bot !in it.nulledBy && (!it.doomed || KEYED_DOOMED && members.size in KEYED_DOOMED_SIZES && keyedFor(bot, seat, it) != null) && (it.key !in leaving || it.aggro || endgame || keyedFor(bot, seat, it) != null) && (!HOLD || !it.big || it.aggro || room.t - it.born >= NyloHold.age(members.size, it.key) || keyedFor(bot, seat, it) != null) }
        val wanted = if (!CLAIMS) open else open.filter { keyedFor(bot, seat, it) != null || !claimedByOther(bot, it) && !reservedForOther(bot, it) }.ifEmpty { open }
        if (wanted.isEmpty()) return null
        tomeOwed(bot, seat)?.let { plan ->
            val big = tomeTarget(plan)
            if (big != null && big.style == Weapon.TomeSpec.hits && bot !in big.nulledBy && room.t - big.born >= plan.age - 1 && bot.vars["varp.sa_energy"] >= TOME_ENERGY &&
                dist(here, room.real(big.npc.coords), size(big)) <= Weapon.TomeSpec.range
            ) return Plan(Weapon.TomeSpec, big, listOf(big), Double.MAX_VALUE, followed = true)
        }
        val cleanup = room.wavesSpawned >= room.wavesTotal
        val untilCheck = room.nextWaveCheck - room.t
        val cap = room.cap
        val count = room.roomAlive
        val standing = everyone.count { room.lifeLeft(it) > untilCheck }
        val pressure = if (cleanup) 0.0 else (standing - cap + 1).coerceAtLeast(0) / 4.0
        val ends = everyone.map { room.lifeLeft(it) + if (it.big) BOOM + LIFE else 0 }.sorted()
        val latest = ends.last()
        val medEnd = ends[ends.size / 2]
        val late = room.wavesSpawned >= LATE_FROM
        val f = DoubleArray(NyloPolicy.FEATURES.size)
        val slot = slot(bot)
        val trend = NyloSequences.trend(members.size, seat.key, slot.wave, slot.attack)
        var best: Plan? = null
        var followed: Plan? = null
        val dinhNow = Weapon.Dinh in seat.kit && room.wavesSpawned >= (DINH_FROM[members.size] ?: 0) && (NyloScales.dinhAt(members.size)?.let { at -> dinhChance(here).also { p -> if (TRACING && p >= at) println("nylodinh ${members[0].first.username} ${seat.key} t${room.t} w${room.wavesSpawned} p ${"%.2f".format(p)}") } >= at } ?: false)
        for (weapon in seat.kit) {
            if (weapon == Weapon.Dinh && bot.vars["varp.sa_energy"] < DINH_ENERGY) continue
            if (weapon == Weapon.Claws && bot.vars["varp.sa_energy"] < CLAW_ENERGY) continue
            if ((weapon == Weapon.Claws || weapon == Weapon.Dinh) && tomeOwed(bot, seat) != null && bot.vars["varp.sa_energy"] - CLAW_ENERGY < TOME_ENERGY) continue
            if (weapon == Weapon.TomeSpec && tomePlan?.seat == seat.key) continue
            if (weapon == Weapon.TomeSpec && bot.vars["varp.sa_energy"] < TOME_ENERGY) continue
            if (weapon in ONCE && weapon in specced[bot].orEmpty()) continue
            if (weapon == Weapon.Chins && chinsLeft(bot) <= 0) continue
            for (target in wanted) {
                if (target.style != weapon.hits) continue
                if (weapon.range <= 1 && !meleeReach(target)) continue
                if (weapon == Weapon.Scythe && loneSmall(target)) continue
                val victims = victims(weapon, target, wanted, here)
                if (weapon == Weapon.Dinh && !dinhNow) continue
                val nulls = nulled(bot, weapon, target, here)
                if (nulls.any { n -> members.all { (m, _) -> m === bot || m in n.nulledBy } }) continue
                val life = room.lifeLeft(target)
                val gone = life + if (target.big) BOOM + LIFE else 0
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
                f[9] = (dist(here, room.real(target.npc.coords), size(target)) - weapon.range - freeWalk).coerceAtLeast(0) / 2.0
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
                val label = target.seqLabel(slot.wave)
                val keyed = keyedFor(bot, seat, target)?.takeIf { c -> c.weapon == null || c.weapon == weapon || !usable(bot, seat, c.weapon) }
                if (keyed == null && scripted && !(label == trend && sequenced(bot, seat, slot)) && !fits(bot, weapon, target)) continue
                f[37] = NyloSequences.share(members.size, seat.key, slot.wave, slot.attack, label)
                var score = weights[NyloPolicy.FEATURES.size + weapon.ordinal]
                for (i in f.indices) score += weights[i] * f[i]
                if (weapon == Weapon.Tome && bot.vars[FLOW_STACKS] > 0) score += FLOW_BONUS
                if (members.size <= SURVIVE_SIZE && target.aggro && targetOf(target) === bot) {
                    score += AGGRO_FIRST
                    if (dist(here, room.real(target.npc.coords), size(target)) <= BITE_REACH && PROTECT.getValue(target.style).let { bot.vars[it] != 1 }) score += AGGRO_UNPRAYED
                }
                val plannedBig = target.big && life > HOLD_LIFE && (!target.aggro || room.t - target.born < AGGRO_HOLD)
                if (plannedBig && planned == Planned.Pop) score += POP_BONUS
                if (weapon == Weapon.Dinh) score += DINH_BONUS
                if (target.onPillar && target.pillarLeft < GUARD_FROM) score += PILLAR_GUARD * (GUARD_FROM - target.pillarLeft) / GUARD_FROM
                if (!(plannedBig && (planned == Planned.Hold || !target.aggro && !popNow(target))) && score > (best?.score ?: 0.0)) best = Plan(weapon, target, victims, score)
                if ((keyed != null || scripted && label == trend && sequenced(bot, seat, slot)) && score > (followed?.score ?: Double.NEGATIVE_INFINITY)) {
                    followed = Plan(weapon, target, victims, score, followed = true)
                    if (keyed != null) keyedPlan[bot] = keyed to target else keyedPlan -= bot
                }
            }
        }
        if (followed != null && ON_TILE) {
            val due = heading[bot]
            if (due != null && chebyshev(here, due.tile) > 1 && room.t <= due.tick) return null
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
        val coming = everyone.filter { it.aggro && targetOf(it) === bot }
        if (coming.isEmpty()) return
        // in a small party, the colour most of them that can reach it are; otherwise the nearest one
        val on = coming.filter { dist(here, room.real(it.npc.coords), size(it)) <= BITE_REACH }
        val style = if (members.size <= SURVIVE_SIZE && on.isNotEmpty()) on.groupingBy { it.style }.eachCount().maxBy { it.value }.key
            else coming.minBy { dist(here, room.real(it.npc.coords), size(it)) }.style
        val prayer = PROTECT.getValue(style)
        if (bot.vars[prayer] != 1) bots.pray(bot, prayer)
    }

    private fun targetOf(t: NyloSolo.Target): Player? {
        val at = room.real(t.npc.coords)
        return members.map { it.first }.filter { it.isSlotAssigned }.minByOrNull { chebyshev(room.real(it.coords), at) }
    }

    /* ---- doing it */

    private fun act(bot: Player, seat: NyloScales.Role, plan: Plan) {
        keyedPlan[bot]?.let { (c, t) ->
            if (plan.followed && plan.target.npc === t.npc && done.getOrPut(bot) { HashSet() }.add("${c.wave}|${c.label}") && TRACING) {
                val spawn = if (c.wave == room.wavesSpawned) room.waveSpawnedAt else room.nextWaveCheck
                val me = room.real(bot.coords)
                println("nylokeyed ${members[0].first.username} ${seat.key} ${c.wave} ${c.label} late ${room.t - (spawn + c.at)} tile ${if (c.x < 0) -1 else maxOf(kotlin.math.abs(me.x - ROOM_X - c.x), kotlin.math.abs(me.z - ROOM_Z - c.z))} big ${t.big} planner ${if (!t.big || t.aggro) "-" else if (popNow(t)) "pop" else "hold"} count ${room.roomAlive}/${room.cap} cleanup ${room.wavesSpawned >= room.wavesTotal}")
            }
        }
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
        aimed[bot] = npc
        if (current(bot) == npc && plan.weapon != Weapon.Barrage) return
        if (plan.weapon == Weapon.Barrage) bots.cast(bot, npc, barrage) else bots.attack(bot, npc)
    }

    private fun current(bot: Player): Npc? = (bot.interaction as? InteractionNpc)?.target

    private fun swingTrace(bot: Player, seat: NyloScales.Role) {
        val target = everyone.firstOrNull { it.npc === current(bot) } ?: aimed[bot]?.let { npc -> everyone.firstOrNull { it.npc === npc } } ?: return
        val weapon = Weapon.entries.firstOrNull { wearing(bot, seat.gear(it)) }?.name?.lowercase() ?: "?"
        val at = slot(bot)
        println("nyloswing ${members[0].first.username} ${decided[bot] ?: "?"} t${room.t - 1} k${target.key}")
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
        const val TRACE_FROM = 99
        /** Tests: a seat whose bot does nothing all room (a player who is completely lost). */
        private val IDLE_SEAT = System.getenv("TOB_NYLO_IDLE_SEAT")
        private const val SCRIPT_KILL_RATE = 0.3
        private const val RUN_TILES = 2
        const val SWINGS_KEPT = 16
        const val PREFIRE_TICKS = 2
        val CRITICAL_LEAD = System.getenv("TOB_NYLO_LEAD")?.toIntOrNull() ?: 2
        const val ROOM_X = 3264
        const val ROOM_Z = 4224
        const val PREFIRE_SLACK = 3
        val MOUTHS = mapOf("W" to CoordGrid(3290, 4248, 0), "E" to CoordGrid(3301, 4248, 0), "S" to CoordGrid(3295, 4243, 0))
        const val BASH_RADIUS = 5
        const val BASH_MAX = 10

        /** A nylo this young is fresh to the Dinh's model; within [DINH_REACH] it's in reach; [OLD_BIG] caps a big's age. */
        const val BASH_FRESH = 24
        const val DINH_REACH = 2
        const val OLD_BIG = 60

        /** When the room says Dinh's, the Dinh's goes (a scheduled attack still comes first). */
        const val DINH_BONUS = 1000.0
        const val DINH_ENERGY = 500
        const val CLAW_ENERGY = 500
        const val TOME_ENERGY = 500
        val ONCE = setOf(Weapon.TomeSpec)
        const val DEATH_CHARGE = "component.magic_spellbook:death_charge"
        const val DEATH_CHARGES = 2
        const val DC_ACTIVE = "varbit.arceuus_death_charge_active"
        const val DC_COOLDOWN = "varbit.arceuus_death_charge_cooldown"
        const val FLOW_STACKS = "varp.zoryas_tome_stacks"
        private const val TOME_LABEL = "tomespec"
        private const val TOME_LATE = 6
        private const val FLOW_BONUS = 3.0
        private val SURVIVE_SIZE = System.getenv("TOB_NYLO_SURVIVE_SIZE")?.toIntOrNull() ?: 1
        private val GUARD_ALWAYS = System.getenv("TOB_NYLO_GUARD_ALWAYS") == "1"
        /** Tests: TOB_NYLO_ONTILE=1 walks onto a critical attack's Blert tile before throwing it. */
        private val ON_TILE = System.getenv("TOB_NYLO_ONTILE") != "0"
        private const val FOOD = "obj.anglerfish"
        private val FOOD_ID = FOOD.asRSCM(RSCMType.OBJ)
        private const val SOLO_FOOD = 10
        private const val DUO_FOOD = 6
        private val EAT_AT = System.getenv("TOB_NYLO_EAT_AT")?.toIntOrNull() ?: 45
        private const val EAT_GAP = 3
        private const val EAT_NOW = 20
        private const val EAT_DELAY = 2
        private val EAT_TIMED = System.getenv("TOB_NYLO_EAT_TIMED") != "0"
        private val FUSE = System.getenv("TOB_NYLO_FUSE")?.toIntOrNull() ?: 2
        private val AGGRO_FIRST = System.getenv("TOB_NYLO_AGGRO_FIRST")?.toDoubleOrNull() ?: 3.0
        private val AGGRO_UNPRAYED = System.getenv("TOB_NYLO_AGGRO_UNPRAYED")?.toDoubleOrNull() ?: 2.0
        private const val BITE_REACH = 2

        /** A nylo biting a pillar below this much of its bar outranks the plan, more the lower it is (pillars bite every 3 ticks). */
        private val GUARD_FROM = System.getenv("TOB_NYLO_GUARD_FROM")?.toDoubleOrNull() ?: 0.35
        private val PILLAR_GUARD = System.getenv("TOB_NYLO_PILLAR_GUARD")?.toDoubleOrNull() ?: 8.0
        private val LOOKAHEAD = System.getenv("TOB_NYLO_LOOKAHEAD")?.toIntOrNull() ?: 3
        private const val FAR = 20
        private const val POP_SPARE = 4
        private val FOLLOW_EARLY = System.getenv("TOB_NYLO_FOLLOW_EARLY")?.toIntOrNull() ?: 0
        private const val FOLLOW_LATE = 4

        /** Bots leave a teammate's kill and scheduled attacks alone (Blert's players know each other's next click). */
        private val CLAIMS = System.getenv("TOB_NYLO_CLAIMS") != "0"

        /** Tests: TOB_NYLO_LEAVE_ON=0 kills every nylo instead of leaving some to run out as Blert's teams do. */
        private val LEAVE = System.getenv("TOB_NYLO_LEAVE_ON") != "0"

        /** Blert's keyed attacks are thrown even at a nylo a teammate's hit already covers (they can't see it coming either). */
        private val KEYED_DOOMED = System.getenv("TOB_NYLO_KEYED_DOOMED") != "0"
        private val KEYED_DOOMED_SIZES = System.getenv("TOB_NYLO_KEYED_DOOMED_SIZES")?.split(",")?.map { it.trim().toInt() }?.toSet() ?: setOf(3)
        private val CLAIM_KILL_SET = System.getenv("TOB_NYLO_CLAIM_KILL")?.toDoubleOrNull()
        private val RESERVE = System.getenv("TOB_NYLO_RESERVE")?.toIntOrNull() ?: 4

        private val PLANNER_GATE = System.getenv("TOB_NYLO_PLANNER_GATE") == "1"
        private val FIT_SLACK = System.getenv("TOB_NYLO_FIT_SLACK")?.toIntOrNull() ?: 1
        private const val STALL_TICKS = 4
        private const val MAX_STALLS = 6
        private const val SPLIT_CLEAR = 6
        /** Each size's cleanup on the server (wave 31 to the last nylocas gone): solo to 5s. */
        private val CLEANUP = (System.getenv("TOB_NYLO_CLEANUP")?.split(',')?.map { it.toInt() } ?: listOf(48, 32, 30, 26, 23)).toIntArray()
        /** Tests: TOB_NYLO_TARGET=0 never leaves a big to go off in the cleanup. */
        private val TARGET = System.getenv("TOB_NYLO_TARGET") != "0"
        private const val SLOTS = true
        private const val AGGRO_HOLD = 6
        private const val RATE_WINDOW = 24
        private const val START_RATE = 0.3
        private const val RATE_FROM_WAVE = 6
        private const val SPLIT_DELAY = 7

        /** A big left alone splits this long after its life runs out (it blows up at 52 and splits at 55). */
        private const val BOOM = 3
        private val HOLD_LIFE = System.getenv("TOB_NYLO_HOLD_LIFE")?.toIntOrNull() ?: 8
        private val HOLD_UNTIL = System.getenv("TOB_NYLO_HOLD_UNTIL")?.toIntOrNull() ?: 29
        private val POP_ROOM = System.getenv("TOB_NYLO_POP_ROOM")?.toIntOrNull() ?: 3
        private const val POP_BONUS = 1.0
        /** Tests: TOB_NYLO_PLANNER=0 plays without the wave planner; TOB_NYLO_POP_EAGER=1/0 forces popping bigs into a roomy room on or off. */
        private val PLANNER_SET = System.getenv("TOB_NYLO_PLANNER")?.let { it != "0" }

        /** Settings trained per size on the room (work/train/search.py): trio plays best without the wave planner, claiming a kill from 70% (g20 retrain; 60% at g18). */
        private val NO_PLANNER_SIZES = setOf(3)
        private val PLANNER_FROM = System.getenv("TOB_NYLO_PLANNER_FROM")?.toIntOrNull() ?: 99
        private val CLAIM_KILL_BY_SIZE = mapOf(3 to 0.7)

        /** Fast trios Dinh's from wave 20 (75 of 85 specs in 188 rooms; the model alone fired at 14-15). */
        private val DINH_FROM = mapOf(3 to 20)

        /** Tests: TOB_NYLO_ENDGAME=1 takes left nylos once the rest are nearly dead (48 rooms: 295.2 against 294.8 without). */
        private val ENDGAME = System.getenv("TOB_NYLO_ENDGAME") == "1"

        /** Tests: TOB_NYLO_HOLD_ON=0 kills bigs whenever, instead of holding them to Blert's fast teams' ages ([NyloHold]). */
        private val HOLD = System.getenv("TOB_NYLO_HOLD_ON") != "0"
        private val POP_EAGER = System.getenv("TOB_NYLO_POP_EAGER")?.let { it == "1" }

        /** Sizes that pop bigs into a roomy room by default: 4s gained 1.5 ticks a room from it (96 rooms); trio and duo none. */
        private val EAGER_SIZES = setOf(4)
        /** Tests: TOB_NYLO_TOMESPEC=0 plays without Blert's tome special. */
        private val TOME_SPECS = System.getenv("TOB_NYLO_TOMESPEC") != "0"
        const val AYAK_CHARGES = "varobj.charges_65535"
        const val AYAK_CHARGE_COUNT = 20_000
        private val CHARGES = ObjChargeManager()
        val STAND_X = 3290..3301
        val STAND_Z = 4243..4254
    }
}
