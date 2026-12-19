package org.rsmod.content.raids.tob.solo

import kotlin.math.floor
import org.rsmod.api.instances.InstanceSession
import org.rsmod.api.player.cheat.hitpointsKeptUntil
import org.rsmod.api.player.output.soundSynth
import org.rsmod.api.player.stat.baseHitpointsLvl
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.player.stat.statSub
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.hit.Hit
import org.rsmod.game.loc.LocAngle
import org.rsmod.game.loc.LocInfo
import org.rsmod.game.loc.LocShape
import org.rsmod.map.CoordGrid

/**
 * The Maiden of Sugadinti (2625 hitpoints, crabs of 75 and blood spawns of 90 for a trio and under; 3062 / 87 / 105 for a
 * four, as Blert's fours have; 3500 / 100 / 120 for a five), for the owner and any
 * bots raiding with them: each attack goes at one of the party at random.
 *
 * - She attacks every 10 ticks from tick 9, at whoever is closest to her centre (ties to the first in the party): Blackstorm at you (36 + 3.5 per crab that reached her; Protect from Magic
 *   halves it; half the time it drains the stat you're attacking with), or blood splats - one on each of the party's
 *   tiles and two more round the furthest of them (landing 2 ticks after the throw beside her, 7 at 10 tiles out; the
 *   two extra a tick later) - after which she can't throw blood for her next two attacks.
 * - A splat hurts and heals her while you stand on it (10 + 2 per crab) and drains prayer; when it dries there's a
 *   chance (10%, 20% if stood on) a blood spawn rises from it. Blood spawns wander leaving a trail that does the same.
 * - At 70%, 50% and 30% two Nylocas Matomenos a player come in from the north and south sides and walk to her (one tile a
 *   tick, frozen ones stay put); one that reaches her heals her twice its hitpoints and makes her hit harder.
 */
class MaidenSolo(owner: Player, session: InstanceSession, d: SoloDeps, origin: CoordGrid, copyBase: CoordGrid) :
    SoloRoom(TobRoom.MAIDEN, owner, session, d, origin, copyBase) {
    override val entry = CoordGrid(3186, 4446, 0)
    override val deadSpots = listOf(CoordGrid(3166, 4460, 0), CoordGrid(3167, 4460, 0), CoordGrid(3166, 4433, 0), CoordGrid(3167, 4433, 0))
    override val chest = CoordGrid(3188, 4448, 0) to LocAngle.West

    override fun inArena(c: CoordGrid): Boolean = c.x in 3160..3184 && c.z in 4435..4458

    private lateinit var maiden: Npc

    /** Procs so far: 1 after the 70s, 2 the 50s, 3 the 30s. */
    var phase = 0
        private set
    private var leaks = 0
    private var throwCooldown = 0
    private var dead = -1

    /** What crabs that reached her healed her, this run, and what her blood did. */
    var healed = 0
        private set

    var bled = 0
        private set

    private class Crab(val npc: Npc, val spot: Int, val born: Int, val wave: Int) {
        var arrived = false
        var leakedAt = -1
    }

    private class Splat(val tile: CoordGrid, val until: Int) {
        var stoodOn = false
    }

    private class Spawn(val npc: Npc) {
        var last: CoordGrid? = null
    }

    private val crabs = ArrayList<Crab>()
    private val splats = ArrayList<Splat>()
    private val incoming = HashMap<CoordGrid, Int>()
    private val landing = HashMap<CoordGrid, Int>()
    private val spawns = ArrayList<Spawn>()
    private val trails = LinkedHashMap<CoordGrid, Pair<LocInfo, Int>>()

    override fun build() {
        phase = 0
        leaks = 0
        throwCooldown = 0
        dead = -1
        killedOn = -1
        emptiedOn = -1
        healed = 0
        bled = 0
        crabs.clear()
        splats.clear()
        incoming.clear()
        landing.clear()
        autos.clear()
        spawns.clear()
        trails.clear()
        maiden = unseenUntilStart(spawn(PHASES[0], CoordGrid(X, Y, 0), hp(HP, entryHp(2500))))
    }

    /** Her hitpoints, her crabs' and her blood spawns' by the party going in: 87.5% of the five's for a four, 75% under. */
    override fun onStart() {
        // the whole team, not just whoever's through the barrier on the tick she starts
        val team = 1 + helpers.count { it.isSlotAssigned }
        val hp = hp(if (team >= 5) HP_5 else if (team == 4) HP_4 else HP, entryHp(2500))
        maiden.baseHitpointsLvl = hp
        maiden.hitpoints = hp
        crabHp = if (team >= 5) CRAB_HP_5 else if (team == 4) CRAB_HP_4 else CRAB_HP
        spawnHp = if (team >= 5) SPAWN_HP_5 else if (team == 4) SPAWN_HP_4 else SPAWN_HP
    }

    private var crabHp = CRAB_HP
    private var spawnHp = SPAWN_HP

    override fun floor(npc: Npc): Int? = if (npc === maiden && dead < 0) 1 else null

    override fun land(npc: Npc, hit: Hit): Int? {
        val replayed = replay?.let { replayed(npc, hit, it) }
        if (npc !== maiden) return replayed
        if (dead >= 0) return 0
        if (emptiedOn >= 0 || killedOn >= 0) {
            if (emptiedOn == t && killedOn < 0) killed()
            return 0
        }
        val damage = replayed ?: hit.damage
        if (freezeArmed && phase < PROC_PCT.size && attacker(hit) != null) {
            freezeArmed = false
            val proc = maiden.baseHitpointsLvl * PROC_PCT[phase] / 100
            if (maiden.hitpoints - damage > proc) maiden.hitpoints = proc + damage
        }
        if (TALLY) {
            val who = attacker(hit)?.username?.filter { it.isLetter() } ?: "other"
            tally.merge("$phase:$who:${hit.type}", damage, Int::plus)
            tally.merge("$phase:$who:n", 1, Int::plus)
        }
        // the crabs come on the tick the hit that takes her past 70 / 50 / 30% lands (Blert: same tick, and she
        // takes the whole hit)
        phases(maiden.hitpoints - damage)
        if (maiden.hitpoints - damage <= 1) {
            emptiedOn = t
            // a hit queued after the killing one and still to come (dragon claws' second pair) is an overkill too
            if (maiden.queueList.queuedAfterCurrent(HIT_QUEUE)) killed()
        }
        return replayed
    }

    /**
     * Her end starts on the tick the killing hit lands when she's overkilled (another hit lands on her emptied bar that
     * tick, showing 0), else the tick after (tob-recorder: a 0 after the kill, death animation the next tick 132 of 133
     * rooms; none, two ticks on 33 of 34): she turns into her dying form and the crabs still up melt; her death animation
     * is the tick after that ([die]).
     */
    private fun killed() {
        if (killedOn >= 0) return
        killedOn = t
        transmog(maiden, DYING_A)
        for (c in crabs) {
            if (!c.npc.isSlotAssigned || c.npc.hitpoints <= 0 || c.leakedAt >= 0) continue
            deathAnim(c.npc)
            c.npc.hitpoints = 0
        }
    }

    private var killedOn = -1

    /** The tick the hit that emptied her bar landed on (-1 until then). */
    private var emptiedOn = -1

    /** A sim hit to play back (`TOB_MAIDEN_REPLAY`, a run with no blood throws, as the sim has none): its landing tick, whose, on what, and its hitsplats in order. */
    private class SimHit(val t: Int, val who: String, val on: String, val kind: String, val splats: ArrayDeque<Int>)

    private val replay: MutableList<SimHit>? =
        System.getenv("TOB_MAIDEN_REPLAY")?.let { java.io.File(it).readLines() }?.filter { it.isNotBlank() }?.mapTo(ArrayList()) { l ->
            val f = l.split(' ')
            SimHit(f[0].toInt(), f[1], f[2], f[3], ArrayDeque(f[4].split('/').map { it.toInt() }))
        }

    /**
     * Tests: the damage the sim's run rolled for this hit - the same player's (any thrall's) of the same kind on the
     * same target landing within a tick of now - so a run with the sim's spawns and rolls can be lined up tick by tick.
     */
    private fun replayed(npc: Npc, hit: Hit, hits: MutableList<SimHit>): Int? {
        val on = if (npc === maiden) "her" else crabs.firstOrNull { it.npc === npc }?.let { "${SPOT_NAMES[it.spot]}@${it.wave}" } ?: return null
        val p = attacker(hit)
        val who = p?.username?.filter { it.isLetter() }?.let { if (it == "ranger") "range" else it }
        val kind = if (p == null) "thrall" else if (hit.type == org.rsmod.game.hit.HitType.Typeless) "veng" else "atk"
        val near = hits.filter { it.kind == kind && (kind == "thrall" || it.who == who) && kotlin.math.abs(it.t - t) <= if (kind == "thrall") THRALL_SLACK else REPLAY_SLACK }
        val e = (near.filter { it.on == on }.ifEmpty { near.filter { it.on == on.substringBefore('@') + "@?" } }).minByOrNull { kotlin.math.abs(it.t - t) }
        if (e == null) {
            println("replay t$t miss $who $kind on $on ours ${hit.damage}")
            return null
        }
        val dmg = e.splats.removeFirst()
        if (e.splats.isEmpty()) hits.remove(e)
        println("replay t$t $who $kind on $on ours ${hit.damage} sim $dmg (sim t${e.t})")
        return dmg
    }

    private val box: IntArray
        get() = intArrayOf(X, Y, X + SIZE - 1, Y + SIZE - 1)

    override fun step() {
        if (dead >= 0) {
            dying()
            return
        }
        if (killedOn >= 0) {
            die()
            return
        }
        if (emptiedOn >= 0 || maiden.hitpoints <= 1) {
            killed()
            return
        }
        val party = party()
        phases()
        if (party.isNotEmpty() && t >= FIRST_ATTACK && (t - FIRST_ATTACK) % ATTACK_EVERY == 0) attack(target(party))
        flicks.clear()
        botFreezes()
        crabs()
        rearmFreeze()
        splats(party)
        bloodSpawns()
    }

    /* ---- her phases and the crabs they bring */

    private fun phases(hp: Int = maiden.hitpoints) {
        val pct = hp * 100.0 / maiden.baseHitpointsLvl
        val want = when {
            pct > 70.0 -> 0
            pct > 50.0 -> 1
            pct > 30.0 -> 2
            else -> 3
        }
        while (phase < want) {
            phase++
            transmog(maiden, PHASES[phase])
            spawnCrabs()
        }
    }

    /** The rotten tomato's freeze practice: crab sets as a party of this size gets (0: the party's own size). */
    private var freezeScale = 0

    /** The next hit from the party on her takes her to her next crab set. */
    private var freezeArmed = false

    /** The crab set (by the tick it came in) that already armed the next one. */
    private var rearmedFor = -1

    /** 4s freeze practice: the spots a bot freezes for you, the other side of the split. */
    private var botSide: Set<String> = emptySet()

    /** One of the rotten tomato's freeze practices is on: her auto drains no stats. */
    private var tomatoPractice = false

    fun freezePractice(scale: Int, botFreezes: Set<String> = emptySet()) {
        freezeScale = scale
        botSide = botFreezes
        tomatoPractice = true
        freezeArmed = true
        rearmedFor = -1
        lastSetAt = -1
        botCasts.clear()
        botReady = 0
        practiceSets = 0
    }

    /** The practice bot's barrages left for this set, in order. */
    private val botCasts = ArrayDeque<BotCast>()

    /** The room tick the practice bot's next barrage is off cooldown on. */
    private var botReady = 0

    /** The practice's sets so far, for `TOB_FREEZE_TRACE`. */
    private var practiceSets = 0

    private fun planBot() {
        botCasts.clear()
        if (botSide.isEmpty()) return
        val here = crabs.filter { it.born == t }.map { SPOT_NAMES[it.spot] }.toSet()
        botCasts += botPlan("S1" in botSide, phase, here)
        practiceSets++
        if (FREEZE_TRACE) println("freezebot ${owner.username} set $practiceSets t$t wave ${PROC_PCT[phase - 1]} here ${here.sorted().joinToString(",")} plan ${botCasts.joinToString { "+${it.at}:${if (it.rush) "rush " else ""}${it.spots.joinToString("/")}" }}")
    }

    /**
     * The practice bot's barrage that's due, before the crabs step (where a four's bot's lands, see [botPlan]): on the
     * crab of its spots that has the most of them within a tile, holding on the cast it and every crab within a tile
     * of it, as a barrage does. Never sooner than [BARRAGE_SPEED] ticks after its last.
     */
    private fun botFreezes() {
        val cast = botCasts.firstOrNull() ?: return
        if (t < lastSetAt + cast.at || t < botReady) return
        botCasts.removeFirst()
        val live = crabs.filter { it.npc.isSlotAssigned && it.npc.hitpoints > 0 && !it.arrived && it.leakedAt < 0 }
        val mine = live.filter { SPOT_NAMES[it.spot] in cast.spots && it.born == lastSetAt && !frozen(it.npc) }
        if (mine.isEmpty()) return
        val covers = { c: Crab -> mine.count { near(it.npc, c.npc) } }
        val target = mine.maxWith(compareBy<Crab> { covers(it) }.thenBy { -gap(it.npc) })
        val held =
            if (cast.rush) {
                listOf(target).filter { org.rsmod.api.combat.commons.CombatEffects.freeze(it.npc, RUSH_FREEZE_TICKS) }
            } else {
                live.filter { near(it.npc, target.npc) && org.rsmod.api.combat.commons.CombatEffects.freeze(it.npc, BARRAGE_FREEZE_TICKS) }
            }
        for (c in held) c.npc.spotanim(if (cast.rush) "spotanim.ice_rush_impact" else "spotanim.ice_barrage_impact")
        sound(if (cast.rush) "synth.ice_rush_impact" else "synth.ice_barrage_impact", real(target.npc.coords), BOT_SOUND_RADIUS)
        botReady = t + BARRAGE_SPEED
        if (FREEZE_TRACE) {
            println("freezebot ${owner.username} set $practiceSets t$t +${t - lastSetAt} cast ${SPOT_NAMES[target.spot]} held ${held.joinToString(",") { "${SPOT_NAMES[it.spot]}@${real(it.npc.coords).let { r -> "${r.x},${r.z}" }}gap${gap(it.npc)}" }} missed ${mine.filter { it !in held }.joinToString(",") { SPOT_NAMES[it.spot] }}")
        }
    }

    private fun near(a: Npc, b: Npc): Boolean = kotlin.math.abs(a.coords.x - b.coords.x) <= 1 && kotlin.math.abs(a.coords.z - b.coords.z) <= 1

    /** The practice bot's first barrage of a set: a tick after the set as the melee freeze, two as the mage. */
    private fun botFirst(): Int = if ("S1" in botSide) 1 else 2

    /** The freeze practice's next set now, as the party's hit would bring it (the practice self-test, `TOB_FREEZE_TEST`). */
    fun practiceProc(): Boolean {
        if (!freezeArmed || phase >= PROC_PCT.size || dead >= 0) return false
        freezeArmed = false
        val proc = maiden.baseHitpointsLvl * PROC_PCT[phase] / 100
        maiden.hitpoints = proc
        phases(proc)
        return true
    }

    /**
     * Freeze practice: hits on the party show but take no hitpoints, and once the last set is past P16 (the last tick a
     * freeze stops its 4s from reaching her) she's back to full hitpoints and the party's next hit brings the next set.
     * After her 30% set she's back to her 70% set, so the sets keep coming.
     */
    private fun rearmFreeze() {
        if (freezeScale <= 0) return
        for (p in listOf(owner) + helpers) {
            if (!p.isSlotAssigned || !contains(p.coords)) continue
            p.hitpointsKeptUntil = d.mapClock.cycle + 1
            if (p.hitpoints < p.baseHitpointsLvl) p.statMap.setCurrentLevel("stat.hitpoints", p.baseHitpointsLvl.toByte())
        }
        if (freezeArmed || phase == 0 || rearmedFor == lastSetAt || t - lastSetAt < FREEZE_DEADLINE) return
        // the bot's first barrage of the next set has to be off cooldown too (4 ticks more after a barrage on the 4s)
        if (botSide.isNotEmpty() && t + botFirst() < botReady) return
        rearmedFor = lastSetAt
        // back to full each time, so she can't be killed here by accident
        maiden.hitpoints = maiden.baseHitpointsLvl
        if (phase == PROC_PCT.size) {
            phase = 0
            transmog(maiden, PHASES[0])
            maiden.hitpoints = maiden.baseHitpointsLvl
        }
        freezeArmed = true
    }

    /** The room tick the latest crab set came in on. */
    private var lastSetAt = -1

    private fun spawnCrabs() {
        lastSetAt = t
        val count = (CRABS_EACH * if (freezeScale > 0) freezeScale else party().size).coerceIn(CRABS_EACH, CRAB_SPOTS.size)
        val left = CRAB_SPOTS.indices.toMutableList()
        val forced = FORCED_SPAWNS?.getOrNull(phase - 1)
        repeat(forced?.size ?: count) { k ->
            val weights = if (UNIFORM_SPAWNS) List(CRAB_WEIGHTS.size) { 1 } else CRAB_WEIGHTS
            var roll = rand(left.sumOf { weights[it] })
            val spot = forced?.get(k) ?: left.first { i -> (roll < weights[i]).also { roll -= weights[i] } }
            left -= spot
            val (x, y) = CRAB_SPOTS[spot]
            val crab = spawn(CRAB, CoordGrid(x, y, 0), hp(crabHp, ENTRY_CRAB_HP))
            // the game spawns them a tile further out and an npc after her in its list takes its first step the same
            // tick; one before her (a lower index) is seen out there and a tick behind (raid recordings: 64 of 64)
            if (crab.slotId < maiden.slotId) crab.telejump(d.collision, at(CoordGrid(x + 1, if (y > CENTRE_Z) y + 1 else y - 1, 0)))
            // the Nylocas Matomenos wiki: a freeze can't miss them from an accurate enough caster
            crab.vars["varn.freeze_guaranteed"] = FREEZE_SURE_ON_ROLL
            if (crab.slotId > maiden.slotId) crab.faceNpc(maiden)
            val c = Crab(crab, spot, t, PROC_PCT[phase - 1])
            crabs += c
        }
        planBot()
    }

    private fun crabs() {
        val it = crabs.iterator()
        while (it.hasNext()) {
            val c = it.next()
            val n = c.npc
            if (!n.isSlotAssigned) {
                it.remove()
                continue
            }
            if (c.leakedAt >= 0) {
                if (t - c.leakedAt >= LEAK_DESPAWN) {
                    despawn(n)
                    it.remove()
                }
                continue
            }
            if (n.hitpoints <= 0 || c.arrived) continue
            // facing her centre, frozen or walking: raid recordings, within 2 of 2048 on 24,500 crab ticks
            n.faceNpc(maiden)
            if (gap(n) <= 1) {
                c.arrived = true
                continue
            }
            if (frozen(n)) continue
            // the game's plain NPC step at her south-west tile: diagonal, else along one axis
            stepToward(n, X, Y)
        }
    }

    /**
     * A crab that stood beside her through the tick's hits melts into her (Blert: she heals the tick after it arrives,
     * and a hit landing on it that tick kills it first, so she gets nothing).
     */
    override fun late() {
        for (c in crabs) {
            val n = c.npc
            if (!c.arrived || c.leakedAt >= 0 || !n.isSlotAssigned || n.hitpoints <= 0) continue
            c.leakedAt = t - 1
            leaks++
            if (FREEZE_TRACE && freezeScale > 0) println("freezebot ${owner.username} leak ${SPOT_NAMES[c.spot]} t$t +${t - c.born} ${if (SPOT_NAMES[c.spot] in botSide) "bot" else "yours"} frozenBefore ${n.vars["varn.freeze_immunity_end_clock"] > 0}")
            healed += n.hitpoints * 2
            recordEvent(LEAK_EVENT, "\"npc\":{\"id\":${n.visType.id},\"roomId\":${n.slotId},\"hitpoints\":${(n.hitpoints shl 16) or n.baseHitpointsLvl}}")
            healNpc(maiden, n.hitpoints * 2)
            deathAnim(n)
            n.hitpoints = 0
        }
    }

    /** A crab beside her is melting into her from the tick after it arrives: hits already on the way still land. */
    override fun attackable(npc: Npc): Boolean = !(npc === maiden && dead >= 0) && crabs.none { it.npc === npc && it.arrived }

    private fun gap(n: Npc): Int {
        val r = real(n.coords)
        val gapX = maxOf(X - (r.x + n.size - 1), r.x - (X + SIZE - 1), 0)
        val gapZ = maxOf(Y - (r.z + n.size - 1), r.z - (Y + SIZE - 1), 0)
        return maxOf(gapX, gapZ)
    }

    /** A crab's death (and its melt into her when it reaches her): the Nylocas Matomenos death animation. */
    fun deathAnim(n: Npc) {
        n.anim(CRAB_DEATH)
    }

    // the room's clock, not the npc's: a crab spawned mid-tick has no clock of its own until the next npc pass
    private fun frozen(n: Npc): Boolean = n.vars["varn.freeze_end_clock"] > d.mapClock.cycle

    /* ---- her attacks */

    /** Whether her next step is an attack (as a bot sees it between ticks). */
    val attacksNext: Boolean
        get() = attacksAt(t)

    /** Whether she attacks on room tick [tick]. */
    fun attacksAt(tick: Int): Boolean = tick >= FIRST_ATTACK && (tick - FIRST_ATTACK) % ATTACK_EVERY == 0

    /** Her centre tile (real), and tiles from it: 3 is the red ring round her, 4 orange and so on. */
    val centre: CoordGrid
        get() = CoordGrid(X + CENTRE, Y + CENTRE, 0)

    fun centreDist(at: CoordGrid): Int = maxOf(kotlin.math.abs(at.x - centre.x), kotlin.math.abs(at.z - centre.z))

    private fun target(party: List<Player>): Player = party.withIndex().minWith(compareBy({ centreDist(real(it.value.coords)) }, { it.index })).value

    private fun attack(p: Player) {
        maiden.facePlayer(p)
        if (replay == null && !NO_THROWS && throwCooldown == 0 && chance(THROW_CHANCE)) {
            throwCooldown = THROW_COOLDOWN
            throwBlood(p)
            return
        }
        if (throwCooldown > 0) throwCooldown--
        maiden.anim(AUTO_SEQ)
        recordAttack(maiden, 1)
        // her shadow slides across the floor upright from her middle, 109 cycles on and 10 a tile (3,573 recorded); the
        // hit shows on the tick it arrives, rounded down (raid recordings: 202 of 210 hits)
        proj(SHADOW_PROJ, maiden, p, delay = SHADOW_START, speed = SHADOW_SPEED, startHeight = 0, endHeight = 0, angle = 0, progress = PROJ_START_OFFSET)
        val lands = (SHADOW_START + SHADOW_SPEED * centreDist(real(p.coords))) / TICK_CYCLES
        val max = floor(BASE_MAX + PER_LEAK * leaks).toInt()
        val roll = rand(0, max)
        // the drain is set on her attack tick, by the gear worn then (players flick a crossbow and quiver on for it)
        val drained = if (tomatoPractice || !chance(0.5)) emptyList() else if (p in flicks) FLICKED_DRAIN else drainStats(p)
        autos[p] = d.mapClock.cycle + lands to (if (entryMode) max / 2 else max)
        // later(n) runs n - 1 ticks on and the hit it queues lands that tick: this one lands on the arrival tick
        later(lands + 1) {
            val q = p.takeIf { it in party() } ?: return@later
            val dmg = if (prays(q, "magic")) roll / 2 else roll
            hurt(q, dmg, source = maiden, overhit = true)
            sound(SHADOW_IMPACT_SOUND, real(q.coords), SOUND_RADIUS)
            if (dmg > 0) for (stat in drained) q.statSub(stat, constant = (dmg + 1) / 5, percent = 0)
        }
    }

    /** The most her auto can hit now. */
    val autoMax: Int
        get() = floor(BASE_MAX + PER_LEAK * leaks).toInt().let { if (entryMode) it / 2 else it }

    /** Where the crab of [spot] comes in (real, its south-west tile). */
    fun spawnAt(spot: String): CoordGrid = CRAB_SPOTS[SPOT_NAMES.indexOf(spot)].let { (x, z) -> CoordGrid(x, z, 0) }

    /** Who has a crossbow and quiver flicked on for her attack this tick, swapped back for their own swing: her drain goes on Ranged. */
    val flicks = HashSet<Player>()

    /** Her autos on their way: the cycle each lands on its target and the most it can hit. */
    val autos = HashMap<Player, Pair<Int, Int>>()

    /** Her drain goes on the combat stats of the target's highest accuracy bonus. */
    private fun drainStats(p: Player): List<String> {
        val b = d.bonuses
        val melee = maxOf(b.offensiveStabBonus(p), b.offensiveSlashBonus(p), b.offensiveCrushBonus(p))
        val ranged = b.offensiveRangedBonus(p)
        val magic = b.offensiveMagicBonus(p)
        return when {
            ranged >= melee && ranged >= magic -> listOf("stat.ranged")
            magic >= melee -> listOf("stat.magic")
            else -> listOf("stat.attack", "stat.strength")
        }
    }

    /**
     * Her blood throw (the wiki): a spot on every player's tile, and three on the one standing furthest from her - theirs
     * and two beside it. Players step off as she throws, so the spots land where they stood.
     */
    private fun throwBlood(p: Player) {
        maiden.anim(THROW_SEQ)
        recordAttack(maiden, 2)
        val party = party()
        val tiles = LinkedHashSet<CoordGrid>()
        for (q in party) tiles += real(q.coords)
        val spots = tiles.size
        val far = party.maxByOrNull { boxDist(real(it.coords).x, real(it.coords).z, X, Y, X + SIZE - 1, Y + SIZE - 1) } ?: p
        val at = real(far.coords)
        var extra = 0
        var tries = 0
        while (extra < FAR_EXTRA && tries++ < 40) {
            val c = CoordGrid(at.x + rand(-1, 1), at.z + rand(-1, 1), 0)
            if (inArena(c) && boxDist(c.x, c.z, X, Y, X + SIZE - 1, Y + SIZE - 1) > 0 && !blocked(c) && tiles.add(c)) extra++
        }
        val farArrives = BLOOD_START_EXTRA + BLOOD_FLIGHT * centreDist(at)
        for ((i, tile) in tiles.withIndex()) {
            val aimed = i < spots
            val arrives = if (aimed) BLOOD_START_AIMED + BLOOD_FLIGHT * centreDist(tile) else farArrives
            projTiles(BLOOD_PROJ, centre, tile, delay = arrives, speed = 0, startHeight = BLOOD_START_HEIGHT, endHeight = 0, angle = BLOOD_SLOPE, start = if (aimed) BLOOD_START_AIMED else BLOOD_START_EXTRA, progress = PROJ_START_OFFSET)
            gfx(SPLAT_GFX, tile, delay = arrives)
            sound(SPLAT_SOUND, tile, SOUND_RADIUS, delay = arrives)
            val lands = arrives / 30
            incoming.merge(tile, 1, Int::plus)
            landing.merge(tile, t + lands, ::minOf)
            later(lands) {
                incoming.computeIfPresent(tile) { _, n -> (n - 1).takeIf { it > 0 } }
                if (tile !in incoming) landing.remove(tile)
                splats += Splat(tile, t + SPLAT_TICKS)
            }
        }
    }

    private fun splats(party: List<Player>) {
        val here = party.associateWith { real(it.coords) }
        val it = splats.iterator()
        while (it.hasNext()) {
            val s = it.next()
            if (t >= s.until) {
                it.remove()
                if ((!tomatoPractice || spawns.size < PRACTICE_MAX_SPAWNS) && chance(if (s.stoodOn) 0.2 else 0.1)) {
                    val n = spawn(BLOOD_SPAWN, s.tile, hp(spawnHp))
                    spawns += Spawn(n)
                    sound(SPLAT_SOUND, s.tile, SOUND_RADIUS)
                }
                continue
            }
            for ((p, tile) in here) {
                if (tile != s.tile) continue
                s.stoodOn = true
                bleed(p)
            }
        }
        // the trails left by blood spawns
        for ((p, tile) in here) if (trails.containsKey(tile)) bleed(p)
        val dry = trails.entries.filter { t >= it.value.second }
        for (e in dry) {
            delLoc(e.value.first)
            trails.remove(e.key)
        }
    }

    /** Standing in her blood: it hurts, heals her 1:1 with the damage you take, and drains prayer. */
    private fun bleed(p: Player) {
        val dmg = rand(1, BLOOD_BASE + BLOOD_PER_LEAK * leaks)
        // she heals exactly what the blood takes from you, as it lands; sourceless, so Vengeance doesn't fire off it
        val dealt = hurt(p, dmg)
        p.soundSynth(BLEED_SOUND)
        val hpBefore = p.hitpoints
        later(1) {
            bled += minOf(dealt, hpBefore)
            healNpc(maiden, minOf(dealt, hpBefore))
        }
        if (!tomatoPractice) p.statSub("stat.prayer", constant = dmg / 2 + 1, percent = 0)
    }

    /** The freeze practice holds prayer: nothing drains it while you're in her room. */
    override fun holdsPrayer(p: Player): Boolean = tomatoPractice

    private fun bloodSpawns() {
        val it = spawns.iterator()
        while (it.hasNext()) {
            val s = it.next()
            val n = s.npc
            if (!n.isSlotAssigned || n.hitpoints <= 0) {
                if (!n.isSlotAssigned) it.remove()
                continue
            }
            val r = real(n.coords)
            if (s.last != null && s.last != r && !trails.containsKey(s.last!!)) {
                trails[s.last!!] = loc(TRAIL, s.last!!, shape = LocShape.CentrepieceStraight) to t + TRAIL_TICKS
            }
            s.last = r
            if (n.routeDestination.isEmpty() && !frozen(n)) {
                var tries = 0
                while (tries++ < 20) {
                    val c = CoordGrid(r.x + rand(-4, 4), r.z + rand(-4, 4), 0)
                    if (inArena(c) && boxDist(c.x, c.z, X, Y, X + SIZE - 1, Y + SIZE - 1) > 1 && !blocked(c)) {
                        n.walk(at(c))
                        break
                    }
                }
            }
        }
    }

    /* ---- the end */

    private fun die() {
        dead = t
        maiden.hitpoints = 0
        if (killedOn < 0) killed()
        maiden.anim(DEATH_A)
        splats.clear()
        mes("The Maiden of Sugadinti is dead.")
    }

    /**
     * After her death animation (raid recordings, 23 of 25 rooms): the crabs that melted are gone a tick on, her blood
     * spawns die a tick later and are gone 3 after that, her second death animation (and form) 3 ticks on, and she's
     * gone and the room complete 7 ticks on.
     */
    private fun dying() {
        val k = t - dead
        if (k == CRABS_GONE) {
            for (c in crabs) if (c.npc.isSlotAssigned) despawn(c.npc)
            crabs.clear()
        }
        if (k == SPAWNS_DIE) for (s in spawns) if (s.npc.isSlotAssigned) s.npc.anim(SPAWN_DEATH)
        if (k == SPAWNS_GONE) {
            for (s in spawns) if (s.npc.isSlotAssigned) despawn(s.npc)
            spawns.clear()
        }
        if (k == DEATH_B_AT) {
            transmog(maiden, DYING_B)
            maiden.anim(DEATH_B)
        }
        if (k == DEATH_END) {
            despawn(maiden)
            cleared = true
            mes("The way on is open: pass the barrier to go on to the Pestilent Bloat.")
        }
    }

    /** A crab as a bot sees it: its spawn and proc tick, tiles from her, the clock its freeze ends on, whether it's melting in. */
    class CrabView(val npc: Npc, val spot: String, val born: Int, val gap: Int, val frozenUntil: Int, val arrived: Boolean)

    fun crabViews(): List<CrabView> =
        crabs.filter { it.npc.isSlotAssigned && it.npc.hitpoints > 0 && it.leakedAt < 0 }
            .map { CrabView(it.npc, SPOT_NAMES[it.spot], it.born, gap(it.npc), it.npc.vars["varn.freeze_end_clock"], it.arrived) }

    /** `TOB_TRIO_TRACE`: her damage taken by phase, attacker and hit type, for comparing with the sim. */
    val tally = java.util.TreeMap<String, Int>()

    /**
     * Her blood on [tile] (a real tile), a spot of hers still in the air for it, or a blood spawn on it or stepping onto
     * it (it leaves its trail where it stood).
     */
    fun bloody(tile: CoordGrid): Boolean =
        splats.any { it.tile == tile } || trails.containsKey(tile) || incoming.containsKey(tile) || spawns.any { s -> s.npc.isSlotAssigned && s.npc.hitpoints > 0 && treads(s.npc, tile) }

    /** Ticks until her blood is on [tile] (a real tile): 0 already, a spot's landing, a spawn's trail; null for none. */
    fun bloodIn(tile: CoordGrid): Int? {
        if (splats.any { it.tile == tile } || trails.containsKey(tile)) return 0
        val live = spawns.filter { s -> s.npc.isSlotAssigned && s.npc.hitpoints > 0 }
        val soonest = listOfNotNull(
            landing[tile]?.let { maxOf(0, it - t) },
            if (live.any { real(it.npc.coords) == tile }) 1 else null,
            if (live.any { treads(it.npc, tile) }) 2 else null,
        )
        return soonest.minOrNull()
    }

    private fun treads(n: Npc, tile: CoordGrid): Boolean {
        val r = real(n.coords)
        if (r == tile) return true
        val dest = n.routeDestination.lastOrNull()?.let { real(it) } ?: return false
        return CoordGrid(r.x + Integer.signum(dest.x - r.x), r.z + Integer.signum(dest.z - r.z), r.level) == tile
    }

    /** A live blood spawn on [tile] (a real tile). */
    fun spawnOn(tile: CoordGrid): Boolean = spawns.any { s -> s.npc.isSlotAssigned && s.npc.hitpoints > 0 && real(s.npc.coords) == tile }

    /** Whether [tile] (a real tile) is under her. */
    fun under(tile: CoordGrid): Boolean = tile.x in X until X + SIZE && tile.z in Y until Y + SIZE

    /** Whether a player on [tile] (a real tile) can hit her in melee: beside her, not on a corner. */
    /** Tiles from [tile] to her nearest edge (1: beside her). */
    fun gapToHer(tile: CoordGrid): Int = maxOf(X - tile.x, tile.x - (X + SIZE - 1), Y - tile.z, tile.z - (Y + SIZE - 1), 0)

    fun besideHer(tile: CoordGrid): Boolean {
        val gx = maxOf(X - tile.x, tile.x - (X + SIZE - 1), 0)
        val gz = maxOf(Y - tile.z, tile.z - (Y + SIZE - 1), 0)
        return maxOf(gx, gz) == 1 && !(gx == 1 && gz == 1)
    }

    val boss: Npc
        get() = maiden

    /** The room tick she died on (-1 while she's up), and the crabs that reached her. */
    val deadAt: Int
        get() = dead

    val leaked: Int
        get() = leaks

    override fun autoTarget(): Npc? =
        if (System.getenv("TOB_LEAK") != null) maiden
        else crabs.firstOrNull { it.npc.isSlotAssigned && it.npc.hitpoints > 0 && it.leakedAt < 0 }?.npc ?: maiden

    override val autoStart: CoordGrid
        get() = CoordGrid(3174, 4446, 0)

    override fun barBoss(): Npc? = maiden

    override fun debug(): String = "maiden ${maiden.hitpoints} phase $phase crabs ${crabs.joinToString(",") { c -> real(c.npc.coords).let { "${it.x}/${it.z}:${c.npc.hitpoints}" } }} leaks $leaks splats ${splats.size} spawns ${spawns.size} trails ${trails.size} dead $dead"

    companion object {
        const val X = 3162
        const val Y = 4444
        const val SIZE = 6
        const val CENTRE = 3
        const val CENTRE_Z = Y + CENTRE
        val PROC_PCT = listOf(70, 50, 30)

        /** Room ticks after a set comes in until a freeze can no longer stop its 4s (the 17th step reaches her): P16. */
        const val FREEZE_DEADLINE = 16

        /** One barrage of the 4s practice's bot: the spots it is for and the tick after its set comes in that it goes on. */
        class BotCast(val spots: List<String>, val at: Int, val rush: Boolean = false)

        /**
         * The 4s freeze practice's bot for one set, as the four's bots freeze theirs (36
         * traced sets of `::maiden4 bots`, 18 Dec): one caster, a barrage every [BARRAGE_SPEED] ticks, each on the
         * room tick a four's bot's lands (before the crabs step that tick).
         *
         * The melee freeze ([melee], you take N1 and S2): the S1 a tick after the set, the N2 at 6, the 3s together
         * at 11, the 4s together at 16. A missing S1 leaves its slot to a bow shot on the 70s and 50s; on the 30s the
         * N2 goes at once. The mage (you take S1, N2, the 3s and the 4s): the N1 at 2, the S2 at 7. With no N1 it ice
         * rushes the S2 at 2 (the owner, 18 Dec): the S2 thaws in time to walk into its set's 4s and be frozen with them.
         * [wave] is 1 to 3 (the 70s, 50s, 30s); [here] the spots that spawned.
         */
        fun botPlan(melee: Boolean, wave: Int, here: Set<String>): List<BotCast> {
            val (one, two) = if (melee) "S1" to "N2" else "N1" to "S2"
            val first = if (melee) 1 else 2
            val keepsSlot = melee && wave != PROC_PCT.size
            val plan = ArrayList<BotCast>()
            if (one in here) plan += BotCast(listOf(one), first)
            if (two in here) plan += BotCast(listOf(two), if (one in here || keepsSlot) first + BARRAGE_SPEED else first, rush = !melee && one !in here)
            if (melee) {
                if (THREES.any { it in here }) plan += BotCast(THREES, THREES_AT)
                if (FOURS.any { it in here }) plan += BotCast(FOURS, FOURS_AT)
            }
            return plan
        }

        /** A barrage's attack speed: the practice bot casts no sooner than this after its last. */
        const val BARRAGE_SPEED = 5

        /** The room ticks after a set that the melee freeze's barrages on the 3s and the 4s land (the last one that still stops the 4s). */
        const val THREES_AT = 11
        const val FOURS_AT = 16
        val THREES = listOf("N3", "S3")
        val FOURS = listOf("N4a", "N4b", "S4a", "S4b")
        val FREEZE_TRACE = System.getenv("TOB_FREEZE_TRACE") != null
        val BOT_FREEZES_FOR_N1_S2 = setOf("S1", "N2", "N3", "S3", "N4a", "N4b", "S4a", "S4b")
        val BOT_FREEZES_FOR_S1_N2 = setOf("N1", "S2")
        const val BARRAGE_FREEZE_TICKS = 32
        const val RUSH_FREEZE_TICKS = 8
        const val BOT_SOUND_RADIUS = 10
        const val THRALL_SLACK = 3
        const val REPLAY_SLACK = 2
        const val HP = 2625
        const val HP_4 = 3062
        const val HP_5 = 3500
        val PHASES = listOf("npc.tob_maiden_100", "npc.tob_maiden_70", "npc.tob_maiden_50", "npc.tob_maiden_30")
        const val DYING_B = "npc.tob_maiden_dying_b"
        const val FIRST_ATTACK = 9
        const val ATTACK_EVERY = 10
        val FLICKED_DRAIN = listOf("stat.ranged")

        /** 1 in 3 once off cooldown, the community figure (Blert's real solos: 47 of 123, which fits). */
        const val THROW_CHANCE = 1.0 / 3

        /** Tests: no blood throws (`TOB_MAIDEN_NO_THROWS`), as the sim has none. */
        val NO_THROWS = System.getenv("TOB_MAIDEN_NO_THROWS") != null
        const val THROW_COOLDOWN = 2
        const val BASE_MAX = 36.5
        const val PER_LEAK = 3.5

        /** The freeze practice keeps at most this many blood spawns up at once. */
        const val PRACTICE_MAX_SPAWNS = 2
        const val BLOOD_BASE = 10
        const val BLOOD_PER_LEAK = 2
        const val SPLAT_TICKS = 10
        const val FAR_EXTRA = 2
        const val TRAIL_TICKS = 42
        const val CRAB = "npc.maiden_elemental"
        const val CRAB_HP = 75
        const val CRAB_HP_4 = 87
        const val CRAB_HP_5 = 100
        const val ENTRY_CRAB_HP = 16
        const val CRABS_EACH = 2
        const val FREEZE_SURE_ON_ROLL = 2

        /** Blert's TOB_MAIDEN_CRAB_LEAK event. */
        const val LEAK_EVENT = 100
        const val LEAK_DESPAWN = 2
        const val BLOOD_SPAWN = "npc.maiden_blood_slug"
        const val SPAWN_HP = 90
        const val SPAWN_HP_4 = 105
        const val SPAWN_HP_5 = 120
        const val AUTO_SEQ = "seq.maiden_attack_special"
        const val THROW_SEQ = "seq.maiden_attack_blood"
        const val DEATH_A = "seq.maiden_death_a"
        const val DEATH_B = "seq.maiden_death_b"
        const val CRABS_GONE = 1
        const val SPAWNS_DIE = 1
        const val SPAWNS_GONE = 4
        const val DEATH_B_AT = 3
        const val DEATH_END = 7
        const val SPAWN_DEATH = "seq.tob_blood_spawn_death"
        const val DYING_A = "npc.tob_maiden_dying_a"
        const val SHADOW_PROJ = "spotanim.maiden_shadow_proj"
        const val BLOOD_PROJ = "spotanim.maiden_blood_proj"
        const val SHADOW_START = 109
        const val SHADOW_SPEED = 10
        const val PROJ_START_OFFSET = 11
        const val BLOOD_START_HEIGHT = 163
        const val BLOOD_SLOPE = 15
        const val BLOOD_START_AIMED = 20
        const val BLOOD_START_EXTRA = 45
        const val TICK_CYCLES = 30
        const val BLOOD_FLIGHT = 15
        const val CRAB_DEATH = "seq.elemental_death"
        const val SPLAT_SOUND = "synth.tob_maiden_blood_impact"
        const val BLEED_SOUND = "synth.tob_maiden_blood_hit"
        const val SHADOW_IMPACT_SOUND = "synth.shadow_barrage_impact"

        /** How far her sounds carry: the reach her own animations' sounds have in the cache. */
        const val SOUND_RADIUS = 15
        const val SPLAT_GFX = "spotanim.maiden_lingering_blood"
        const val TRAIL = "loc.tob_maiden_blood"

        /** Blert's ten crab spawns (N1-N4 outer, S1-S4 outer), and how often each came in Blert's 50 fastest trios. */
        val CRAB_SPOTS =
            listOf(
                3173 to 4456, 3177 to 4456, 3181 to 4456, 3185 to 4454, 3185 to 4456,
                3173 to 4436, 3177 to 4436, 3181 to 4436, 3185 to 4438, 3185 to 4436,
            )
        val CRAB_WEIGHTS = listOf(44, 66, 110, 109, 107, 59, 79, 107, 109, 104)

        /** `TOB_CRAB_UNIFORM`: every spawn as likely (the sim's draw), for comparing runs with it. */
        val UNIFORM_SPAWNS = System.getenv("TOB_CRAB_UNIFORM") != null
        val TALLY = System.getenv("TOB_TRIO_TRACE") != null

        /** `TOB_CRAB_SPAWNS` (tests, e.g. from a sim run): each wave's spots, `N2,N3,N4a,S1,S4a,S4b;...` - 70s;50s;30s. */
        val FORCED_SPAWNS: List<List<Int>>? by lazy { System.getenv("TOB_CRAB_SPAWNS")?.split(';')?.map { w -> w.split(',').map { SPOT_NAMES.indexOf(it.trim()) } } }
        val SPOT_NAMES = listOf("N1", "N2", "N3", "N4a", "N4b", "S1", "S2", "S3", "S4a", "S4b")
    }
}
