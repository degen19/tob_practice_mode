package org.rsmod.content.raids.tob.solo

import dev.openrune.rscm.RSCM.asRSCM
import kotlin.math.abs
import org.rsmod.api.config.refs.done.hitmark_groups
import org.rsmod.api.instances.InstanceSession
import org.rsmod.api.invtx.invAdd
import org.rsmod.api.mechanics.toxins.impl.PlayerPoison
import org.rsmod.api.player.output.soundSynth
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.table.TobXarpusScalesRow
import org.rsmod.game.client.NoopClient
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.util.EntityFaceAngle
import org.rsmod.game.hit.Hit
import org.rsmod.game.loc.LocAngle
import org.rsmod.game.loc.LocInfo
import org.rsmod.game.loc.LocShape
import org.rsmod.map.CoordGrid

/**
 * Xarpus, for the party that came in (Blert's 50 fastest rooms of each scale: [TobXarpusScalesRow]).
 *
 * - The exhumeds: he sits in his pool (the feeding form) and can't be hurt. Exhumeds come up every 12 ticks in a solo,
 *   8 in duos and trios, 4 in 4s and 5s (7 / 9 / 12 / 15 / 18 of them), from the first instance tick 1 at or after
 *   tick 8, and each lasts 11 (so up to three are up at once); from its third tick each one sends him an orb of energy
 *   every tick nobody stands on it (20 / 16 / 12 / 9 / 8 hitpoints). 20 ticks after the last one comes up he rises.
 * - Phase 2: every 4 ticks he spits poison at the next player in turn; it leaves 2 ticks later, lands on the tile they
 *   stood on and leaves a pool, then bounces once or twice: to the tiles the next players in turn stood on when he
 *   spat, or random tiles once there's nobody left. Stand under him on the tick he spits and he throws nothing. Under
 *   him he tramples you every tick (7-13 a tick over two hits of 3-7; not on his corner tiles, nor while he screeches). Acid is
 *   poison (the raid recordings; Blert): a spit landing on or beside you is a 4-9 poison splat, each tick in a pool 4-8 two ticks
 *   on, and either poisons you (severity 10: 2 every 30 ticks).
 * - At 34% of his hitpoints after the heals (tob-recorder, 6 rooms), on his next 4-tick cycle, he screeches: no more spitting. 8 ticks later he starts staring at one quarter of
 *   the room and turns to another every 8 ticks (never the same one twice; Blert: none of it before the first turn);
 *   attack him from the quarter he's looking at and he spits back for 50-80.
 */
class XarpusSolo(owner: Player, session: InstanceSession, d: SoloDeps, origin: CoordGrid, copyBase: CoordGrid) :
    SoloRoom(TobRoom.XARPUS, owner, session, d, origin, copyBase) {
    override val entry = CoordGrid(3170, 4378, 1)
    override val deadSpots = listOf(CoordGrid(3157, 4383, 1), CoordGrid(3157, 4391, 1), CoordGrid(3183, 4383, 1), CoordGrid(3183, 4387, 1), CoordGrid(3183, 4391, 1))
    override val chest = CoordGrid(3171, 4375, 1) to LocAngle.West

    override fun inArena(c: CoordGrid): Boolean = c.level == 1 && c.x in 3160..3180 && c.z in 4380..4394

    lateinit var xarpus: Npc
        private set
    private lateinit var scale: TobXarpusScalesRow
    var phase = 0
        private set
    private var hp = SOLO_HP
    private var exhumeds = 0
    private var firstExhumed = -1
    var screechAt = -1

        private set
    var heals = 0
        private set
    var gaze = -1
        private set
    private var gazeAt = 0
    private var nextGaze = -1
    private var lastSpitBack = -100
    var nextSpit = 0
        private set
    private var spitTurn = 0
    private var spits = 0
    private var gazes = 0
    private val replay: RoomReplayHooks.XarpusReplay? get() = RoomReplayHooks.xarpus

    private fun trace(what: String, at: Int = t) {
        if (replay != null) println("xartrace t$at $what")
    }

    private fun local(c: CoordGrid): String = "${c.x - X},${c.z - Y}"

    /** What each player has taken from him (acid, poison, trampling, spit-backs). */
    val taken = HashMap<Player, Int>()
    var dead = -1
        private set

    /** His bar was emptied this tick or last and he hasn't died yet; [overkilled]: a hit has landed on it since. */
    private var emptied = false
    private var overkilled = false

    /** His last spit: the tick and who it went at. */
    var lastSpitAt = -1
        private set
    var lastSpitTarget: Player? = null
        private set

    class Exhumed(val loc: LocInfo, val tile: CoordGrid, val born: Int) {
        val heals = ArrayList<Int>()

        /** The tick it sinks: it heals him on every tick before this nobody stands on it. */
        val gone: Int
            get() = born + EXHUMED_LIFE
    }

    private val exhumedsUp = ArrayList<Exhumed>()
    private val pools = HashMap<CoordGrid, LocInfo>()

    /** Tiles that burn underfoot: a splash's tile from when its hits are settled, the tick before its pool shows. */
    private val burning = HashSet<CoordGrid>()

    val exhumedsNow: List<Exhumed>
        get() = exhumedsUp

    val pooled: Set<CoordGrid>
        get() = pools.keys

    /** The room tick he rises on, once the first exhumed is up (-1 before). */
    val riseAt: Int
        get() = if (practiceRiseAt >= 0) practiceRiseAt else if (firstExhumed < 0) -1 else FIRST_EXHUMED + (scale.exhumeds - 1) * scale.exhumedGap + RISE_AFTER_LAST

    private var practiceRiseAt = -1

    /** The tick the next exhumed comes up (-1 before the first and after the last). */
    val nextExhumedAt: Int
        get() = if (firstExhumed < 0 || exhumeds >= scale.exhumeds) -1 else firstExhumed + exhumeds * scale.exhumedGap

    /** The tick he next turns his stare (-1 outside phase 3). */
    val nextTurnAt: Int
        get() = if (phase == 3) gazeAt + GAZE_TICKS else -1

    /** The tick of his first turn, 8 after the screech (-1 before it). */
    val firstTurnAt: Int
        get() = if (screechAt < 0) -1 else screechAt + GAZE_TICKS

    /** The tick of the turn after his next one (-1 before phase 3). */
    val turnAfterNext: Int
        get() = if (phase == 3) gazeAt + 2 * GAZE_TICKS else -1

    /** The tick of his first turn once the screech is due (-1 till then). */
    fun firstTurnDue(): Int = screechDue().let { if (it < 0) -1 else it + GAZE_TICKS }

    /**
     * The tick he'll screech on, once he's at or under 25% in phase 2 (-1 till then): the next instance tick 1. Asked
     * between steps, when [t] is the next one and [instanceTick] still the last one's.
     */
    fun screechDue(): Int {
        if (phase != 2 || xarpus.hitpoints > hp * SCREECH_PCT / 100) return -1
        return maxOf(t, nextSpit)
    }

    /** Who his next spit goes at. */
    fun nextSpitAt(): Player? = order().let { if (it.isEmpty()) null else it[Math.floorMod(spitTurn, it.size)] }

    override fun build() {
        phase = 0
        hp = hp(SOLO_HP, entryHp(ENTRY_FIVE_HP))
        exhumeds = 0
        firstExhumed = -1
        practiceRiseAt = -1
        practiceHold = false
        screechAt = -1
        heals = 0
        gaze = -1
        nextGaze = -1
        dead = -1
        emptied = false
        overkilled = false
        spitTurn = 0
        spits = 0
        gazes = 0
        lastSpitAt = -1
        lastSpitTarget = null
        taken.clear()
        exhumedsUp.clear()
        pools.clear()
        burning.clear()
        xarpus = spawn(COMBAT, CoordGrid(X + 1, Y + 1, 1), hp)
        transmog(xarpus, STATIC)
        blockPlayers(CENTRE, 1, true)
    }

    /**
     * A player's "ready to fight?" answer comes in after the room's tick has gone by, a tick after the 4 they clicked
     * on, so the fight starts on that tick: entering on a 4 brings the first exhumed on room tick 8, as Blert has it,
     * not 11. Bots (no client) start on the 4 itself, inside the rooms' tick.
     */
    override fun start() {
        if (t >= 0) return
        super.start()
        if (owner.client !== NoopClient) tick()
    }

    override fun onStart() {
        val size = (1 + helpers.size).coerceIn(1, MAX_PARTY)
        scale = TobXarpusScalesRow.all().first { it.party == size }
        hp = hp(scale.hitpoints, entryHp(ENTRY_FIVE_HP, size))
        xarpus.baseHitpointsLvl = hp
        xarpus.hitpoints = hp
    }

    /** The order he spits in (and the bounces follow): the owner, then the others as they came in. */
    private fun order(): List<Player> {
        val all = listOf(owner) + helpers
        val ordered = replay?.spitOrder()?.mapNotNull { all.getOrNull(it) } ?: all
        return party().let { here -> ordered.filter { it in here } }
    }

    override fun floor(npc: Npc): Int? = if (npc === xarpus && dead < 0) 1 else null

    override fun land(npc: Npc, hit: Hit): Int? {
        if (npc !== xarpus) return null
        if (phase == 0 || dead >= 0) return 0
        if (phase >= 2 && xarpus.hitpoints <= 1) {
            overkilled = true
            return 0
        }
        if (practiceHold && attacker(hit) != null) {
            practiceHold = false
            nextSpit = t + SPIT_EVERY
        }
        // every hitsplat from the quarter he's staring at comes back: 50-75, raised by 40% of the boost his exhumed
        // heals gave him (wiki), so a scythe's three splats are three spits back
        if (phase == 3 && hit.isFromPlayer) {
            val p = attacker(hit) ?: inside()
            val seen = if (hit.queueTag == 0) p != null && gaze in quarters(real(p.coords)) else hit.queueTag == SEEN
            if (p != null && seen) {
                lastSpitBack = t
                val boost = (hp - scale.hitpoints).coerceAtLeast(0).toDouble() / scale.hitpoints
                p.spotanim("spotanim.tob_xarpus_acidsplash")
                harm(p, (rand(SPIT_BACK_MIN, SPIT_BACK_MAX) * (1 + 0.4 * boost)).toInt())
            }
        }
        return hit.damage
    }

    /**
     * An attack thrown while he isn't looking the thrower's way doesn't come back, even if he turns before it lands. One
     * thrown on a turn's tick is judged on where he turns to (the turn comes first; rooms step before players do, so
     * his step for that tick is still to come).
     */
    override fun queued(npc: Npc, hit: org.rsmod.game.hit.HitBuilder) {
        if (npc !== xarpus || phase != 3) return
        val p = attacker(hit) ?: return
        val looking = if (t - gazeAt >= GAZE_TICKS) nextGaze else gaze
        hit.queueTag = if (looking in quarters(real(p.coords))) SEEN else UNSEEN
    }

    override fun step() {
        // he wakes on room tick 0, as in the game: ToB QoL starts Xarpus on it
        if (t == 0) transmog(xarpus, FEEDING)
        if (dead >= 0) {
            when (t - dead) {
                DEATH_B_AT -> {
                    transmog(xarpus, "npc.xarpus_death")
                    xarpus.anim("seq.tob_xarpus_death_b")
                    trace("deathb")
                }
                DEATH_B_AT + DEATH_B_TICKS -> {
                    despawn(xarpus)
                    trace("gone")
                }
                DEATH_TICKS -> {
                    cleared = true
                    mes("The way on is open: leave by the north barrier for Verzik Vitur.")
                }
            }
            return
        }
        when (phase) {
            0 -> exhumedPhase()
            else -> fight()
        }
    }

    /* ---- the exhumeds */

    private fun exhumedPhase() {
        val stood = (listOf(owner) + helpers).filter { it.isSlotAssigned && contains(it.coords) && inArena(real(it.coords)) }.map { real(it.coords) }.toSet()
        val up = exhumedsUp.iterator()
        while (up.hasNext()) {
            val e = up.next()
            val age = t - e.born
            if (age == EXHUMED_LIFE - 1) {
                d.worldRepo.locAnim(e.loc, "seq.tob_xarpus_exhumed_end")
                sound(EXHUMED_CLOSE_SOUND, e.tile, SOUND_RADIUS)
            }
            if (age == 1) d.worldRepo.locAnim(e.loc, "seq.tob_xarpus_exhumed_loop")
            if (age >= EXHUMED_LIFE) {
                delLoc(e.loc)
                recordExhumed(e)
                up.remove()
            } else if (age >= HEAL_FROM && e.tile !in stood) {
                e.heals += t
                heals++
                trace("heal ${local(e.tile)}")
                // as recorded (141): 10 cycles a tile, 0 to 270 at slope 50; the heal shows as it arrives
                val lands = projTiles("spotanim.tob_xarpus_exhumed_energyorb", e.tile, CoordGrid(X + 2, Y + 2, 1), speed = ORB_SPEED, startHeight = 0, endHeight = ORB_END_HEIGHT, angle = ORB_SLOPE) + 1
                sound(HEAL_SHOT_SOUND, e.tile, SOUND_RADIUS)
                xarpus.anim("seq.tob_xarpus_absorb")
                // his max rises with each heal, and the heal shows as a hitsplat on him when the orb reaches him
                later(lands) {
                    sound(SWALLOW_SOUND, real(xarpus.coords), SOUND_RADIUS)
                    hp += scale.heal
                    xarpus.baseHitpointsLvl = hp
                    healNpc(xarpus, scale.heal)
                }
            }
        }
        if (firstExhumed < 0 && t >= FIRST_EXHUMED && instanceTick == CYCLE_TICK) {
            firstExhumed = t
            logger.info { "xarpus: first exhumed at t$t, clock ${d.mapClock.cycle}" }
        }
        if (firstExhumed >= 0 && exhumeds < scale.exhumeds && (t - firstExhumed) % scale.exhumedGap == 0) {
            exhumeds++
            val tile = replay?.exhumed(exhumeds - 1)?.let { (dx, dz) -> CoordGrid(X + dx, Y + dz, 1) } ?: exhumedTile()
            trace("exhumed ${local(tile)}")
            // a ground decoration (you stand on it), rising, looping, then sinking
            val l = loc("loc.tob_xarpus_exhumed", tile, shape = LocShape.GroundDecor)
            d.worldRepo.locAnim(l, "seq.tob_xarpus_exhumed_start")
            sound(EXHUMED_OPEN_SOUND, tile, SOUND_RADIUS)
            exhumedsUp += Exhumed(l, tile, t)
        }
        if (firstExhumed >= 0 && t >= riseAt) rise()
    }

    /** The rotten tomato's Phase 2: the last exhumed just up, the party's leader on it and the rest round it. */
    fun practicePhase2(access: ProtectedAccess) {
        val tile = exhumedTile()
        val round = (-1..1).flatMap { dx -> (-1..1).map { dz -> CoordGrid(tile.x + dx, tile.z + dz, 1) } }
            .filter { it != tile && boxDist(it.x, it.z, X, Y, X + 4, Y + 4) > 0 && !blocked(it) && inArena(it) }
        practiceStart(access, listOf(tile) + round) {
            exhumeds = scale.exhumeds
            firstExhumed = t
            practiceRiseAt = t + RISE_AFTER_LAST
            val l = loc("loc.tob_xarpus_exhumed", tile, shape = LocShape.GroundDecor)
            d.worldRepo.locAnim(l, "seq.tob_xarpus_exhumed_start")
            sound(EXHUMED_OPEN_SOUND, tile, SOUND_RADIUS)
            exhumedsUp += Exhumed(l, tile, t)
        }
    }

    /**
     * The rotten tomato's Phase 3: he's risen and a hitpoint over his screech, and stays put without spitting until the
     * party's first hit (the one that should push him under it).
     */
    fun practicePhase3(access: ProtectedAccess) {
        practiceStart(access, P3_PRACTICE_TILES) {
            exhumeds = scale.exhumeds
            firstExhumed = t
            practiceRiseAt = t
            rise()
            xarpus.hitpoints = hp * SCREECH_PCT / 100 + 1
            practiceHold = true
        }
    }

    /** Phase 3 practice: no spits until the party's first hit on him lands. */
    private var practiceHold = false

    private fun exhumedTile(): CoordGrid {
        repeat(60) {
            val c = CoordGrid(rand(ARENA_MIN_X, ARENA_MAX_X), rand(ARENA_MIN_Y, ARENA_MAX_Y), 1)
            if (boxDist(c.x, c.z, X, Y, X + 4, Y + 4) > 0 && !blocked(c) && exhumedsUp.none { it.tile == c }) return c
        }
        return CoordGrid(3164, 4388, 1)
    }

    private fun recordExhumed(e: Exhumed) =
        recordEvent(141, "\"xarpusExhumed\":{\"spawnTick\":${e.born},\"healAmount\":${scale.heal},\"healTicks\":${e.heals}}", e.tile)

    private fun rise() {
        for (e in exhumedsUp) {
            delLoc(e.loc)
            recordExhumed(e)
        }
        exhumedsUp.clear()
        recordEvent(140, "\"xarpusPhase\":1")
        trace("rise")
        blockPlayers(CENTRE, 1, false)
        phase = 2
        xarpus.resetTransmog()
        // one step to his south-west tile, not a jump: a jump re-adds him, and the game (Blert, ToB QoL) has a change
        xarpus.walk(at(X, Y, 1))
        xarpus.anim("seq.tob_xarpus_fly_up")
        nextSpit = t + FIRST_SPIT
        mes("Xarpus rises from his pool!")
    }

    /* ---- the fight */

    /**
     * He dies on the tick the killing hit lands when he's overkilled (another hit lands on his emptied bar that tick,
     * showing 0), else the tick after; his form change, despawn and the room's end follow from there (tob-recorder, 19
     * rooms: a 0 after the kill, death animation with it 13 of 13; no 0, a tick later 5 of 6). The check runs once the
     * tick's hits are in, not on the room's next step.
     */
    override fun late() {
        if (t <= 0 || phase < 2 || dead >= 0) return
        val bar = replay?.xarpusBar(t - 1)
        if (bar != null) xarpus.hitpoints = ((hp * bar + 99) / 100).coerceIn(0, hp)
        if (xarpus.hitpoints > 1) return
        if (bar != null || overkilled || overkilled(xarpus) || emptied) die(t - 1) else emptied = true
    }

    private fun die(at: Int) {
        dead = at
        trace("death", at)
        xarpus.hitpoints = 0
        xarpus.anim("seq.tob_xarpus_death_a")
        sound(DEATH_SOUND, real(xarpus.coords), DEATH_SOUND_RADIUS)
        for ((c, l) in pools) {
            delLoc(l)
            gfx(POOL_END[rand(POOL_END.size)], c)
        }
        pools.clear()
        burning.clear()
        mes("Xarpus is dead.")
    }

    private fun fight() {
        if (xarpus.hitpoints <= 1 && !emptied) {
            die(t)
            return
        }
        // the screech, on his next cycle at or under 25% (of his hitpoints after the heals)
        if (phase == 2 && xarpus.hitpoints <= hp * SCREECH_PCT / 100 && t >= nextSpit && !practiceHold) {
            phase = 3
            screechAt = t
            recordEvent(140, "\"xarpusPhase\":2")
            // no animation, and he holds the way he faced his last spit until his first turn (the raid recordings)
            xarpus.resetFaceEntity()
            sound(SCREECH_SOUND, real(xarpus.coords), SOUND_RADIUS)
            xarpus.say("Screeeeech!")
            mes("Xarpus begins to stare intently.")
            gazeAt = t
            nextGaze = replay?.gaze(0) ?: rand(4)
            trace("screech")
        }
        val party = party()
        for (p in party) poison(p)
        for (p in party) trample(p)
        // the 4-tick rhythm never shifts: a spit with nobody to aim at is skipped, not delayed
        if (phase == 2 && t >= nextSpit && !practiceHold) {
            while (nextSpit <= t) nextSpit += SPIT_EVERY
            if (party.isNotEmpty()) spit()
        }
        if (phase == 3 && t - gazeAt >= GAZE_TICKS) turn()
    }

    fun under(c: CoordGrid): Boolean = boxDist(c.x, c.z, X, Y, X + 4, Y + 4) == 0

    /** Under him off his corners he tramples instead of spitting (on a corner tile he spits at you as anywhere). */
    private fun spitless(c: CoordGrid): Boolean = under(c) && !corner(c)

    private fun corner(c: CoordGrid): Boolean = (c.x - X == 0 || c.x - X == 4) && (c.z - Y == 0 || c.z - Y == 4)

    private fun spit() {
        val order = order()
        val start = Math.floorMod(spitTurn, order.size)
        // down the orb order; one under him being trampled is passed over for the next, and with nobody to aim at
        // there's no spit (the owner)
        val k = (0 until order.size).map { (start + it) % order.size }.firstOrNull { !spitless(real(order[it].coords)) }
        if (k == null) {
            spitTurn = start + 1
            return
        }
        spitTurn = k + 1
        val p = order[k]
        val tile = real(p.coords)
        lastSpitAt = t
        lastSpitTarget = p
        trace("spit ${local(tile)}")
        recordAttack(xarpus, 10)
        // he turns once, to the tile it's thrown at, and holds that way: no lock on you as you move (the owner)
        xarpus.faceSquare(at(tile))
        // his throw, once a spit, on the tick you see it sent (the queue runs a tick sooner than it's told); its sound is
        // the animation's, a tick in, the tick before the next read (432 recorded spit sounds; the owner's)
        later(THROW_AFTER) { if (phase == 2 && xarpus.isSlotAssigned) xarpus.anim("seq.tob_xarpus_attack_ranged") }
        // the next players in turn, but none stood on the spit's own tile: a stacked duo's bounce goes to a random tile
        // (the raid recordings: 43 of 43), and in 4s it skips the stacked one for the next (8 of 8)
        val next = (1 until order.size).map { real(order[(k + it) % order.size].coords) }.filter { it != tile }
        val bounces = replay?.bounces(spits) ?: rand(1, MAX_BOUNCES)
        spits++
        // the raid recordings (417 spits): aimed at the tile you stood on 2 ticks before you see it, it leaves the tick
        // after his throw (with its sound) and arrives a tick per tile from his centre. It splashes as it arrives, but a
        // tick later in a solo and on his first spit (the recordings: first spits 18 of 21 late, solos after it 145 of
        // 170 late, trios and 4s 325 of 348 on arrival; duos 56 of 103 on arrival)
        val late = if (spits == 1 || scale.party == 1) 1 else 0
        val lands = projTiles("spotanim.tob_xarpus_acidspit", CoordGrid(X + 2, Y + 2, 1), tile, delay = 0, speed = 30, startHeight = 400, endHeight = 0, start = SPIT_START, progress = SPIT_START_OFFSET, angle = 16) + late
        val from = t + SPIT_LEAVES
        later(lands) { splat(tile, bounceTo(next, bounces), from) }
    }

    /** The next players' tiles in turn, then random tiles. */
    private fun bounceTo(next: List<CoordGrid>, n: Int): List<CoordGrid?> = (0 until n).map { next.getOrNull(it) }

    /** The acid lands on [tile], hurting whoever stands there, and bounces on ([to]: a tile, or null for a random one). */
    private fun splat(tile: CoordGrid, to: List<CoordGrid?> = emptyList(), from: Int = t, bounced: CoordGrid? = null) {
        // acid in flight as he screeches still lands and bounces (the raid recordings: 98 splashes after it, 19 of 19 rooms)
        if (phase < 2 || dead >= 0) return
        // the tile burns from the tick before it shows (pools: see [poison])
        burning += tile
        later(1) { splash(tile, to, from, bounced) }
    }

    private fun splash(tile: CoordGrid, to: List<CoordGrid?>, from: Int, bounced: CoordGrid?) {
        if (dead >= 0) return
        val origin = bounced?.let { "{\"x\":${it.x},\"y\":${it.z}}" } ?: "null"
        recordEvent(142, "\"xarpusSplat\":{\"source\":${if (bounced == null) 1 else 2},\"startTick\":$from,\"bounceFrom\":$origin}", tile)
        trace("splat ${local(tile)}")
        // its hits land as it shows, on whoever stood within a tile of it the tick before (the raid recordings: 112 of
        // 112 players within a tile the tick before were hit on the splash's tick)
        for (p in party()) {
            val at = real(p.coords)
            if (maxOf(abs(at.x - tile.x), abs(at.z - tile.z)) <= 1) acid(p, rand(SPLAT_MIN, SPLAT_MAX))
        }
        gfx("spotanim.tob_xarpus_acidsplash", tile)
        sound(ACID_FLOOR_SOUND, tile, SOUND_RADIUS)
        if (tile !in pools) {
            val pool = loc("loc.tob_xarpus_acidpool", tile)
            pools[tile] = pool
            d.worldRepo.locAnim(pool, "seq.tob_xarpus_acid_splat_start")
            later(1) { if (pools[tile] === pool) d.worldRepo.locAnim(pool, "seq.tob_xarpus_acid_splat_loop") }
        }
        val targets = ArrayList<CoordGrid>(to.size)
        for (c in to) {
            if (c != null) {
                targets += c
                continue
            }
            var tries = 0
            while (tries++ < 100) {
                val r = CoordGrid(rand(ARENA_MIN_X, ARENA_MAX_X), rand(ARENA_MIN_Y, ARENA_MAX_Y), 1)
                if (r == tile || r in targets || blocked(r) || under(r)) continue
                targets += r
                break
            }
        }
        for (c in targets) {
            // a bounce goes out on its spit's splash and splashes on the tick it arrives, a tick per tile plus one
            // (recordings: 314 of 386 sent on the splash; 380 of 398 splash as the projectile ends)
            val lands = projTiles("spotanim.tob_xarpus_acidspit", tile, c, delay = BOUNCE_FLIGHT_BASE, speed = 30, startHeight = 0, endHeight = 0, angle = BOUNCE_SLOPE, start = BOUNCE_START, progress = SPIT_START_OFFSET)
            val leaves = t
            // its hits are settled the tick before it shows, as the spit's are
            later(lands - 1) { splat(c, from = leaves, bounced = tile) }
        }
    }

    /**
     * Under him once he's up (spitting or staring): trampled every tick, two ticks later, for 7-13 in all (even odds)
     * split over two hits of 3-7 each (the owner: 4-4, 4-6, 5-5..., never 3-3 or 7-7). Each hit lands on its own, so
     * Redemption can go off between them: stepping under on 8 is always safe.
     */
    private fun trample(p: Player) {
        if (!tramples(real(p.coords))) return
        val total = rand(TRAMPLE_TOTAL_MIN, TRAMPLE_TOTAL_MAX)
        val first = rand(maxOf(TRAMPLE_HIT_MIN, total - TRAMPLE_HIT_MAX), minOf(TRAMPLE_HIT_MAX, total - TRAMPLE_HIT_MIN))
        // 7-13 in Entry mode too (the owner)
        harm(p, first, TRAMPLE_DELAY, entryHalves = false)
        harm(p, total - first, TRAMPLE_DELAY, entryHalves = false)
    }

    /**
     * Whether standing on a tile gets you trampled this tick (the owner's, and Blert's): anywhere under him from phase 2
     * on but his four corner tiles, and not while he screeches (his wings-up, seq.tob_xarpus_fly_up, 3 ticks).
     */
    fun tramples(c: CoordGrid): Boolean {
        if (phase < 2 || !under(c) || (screechAt >= 0 && t - screechAt < SCREECH_TICKS)) return false
        val dx = c.x - X
        val dz = c.z - Y
        return !((dx == 0 || dx == 4) && (dz == 0 || dz == 4))
    }

    private fun harm(p: Player, damage: Int, delay: Int = 1, entryHalves: Boolean = true) {
        taken.merge(p, hurt(p, damage, source = xarpus, delay = delay, veng = false, entryHalves = entryHalves), Int::plus)
    }

    /**
     * Standing in a pool: 4-8 a tick, two ticks on (the recordings: 48 of 48), and poisoned. The hit shows a tick after
     * the tile you stood on (the raid recordings: pool hits on tick T from where you stood on T-2).
     */
    private fun poison(p: Player) {
        if (real(p.coords) !in burning) return
        p.soundSynth(ACID_BURN_SOUND)
        acid(p, rand(POOL_MIN, POOL_MAX), delay = 2)
    }

    /**
     * Acid on a player (a pool underfoot, or a spit landing on them): a poison splat, and poison at
     * [POISON_SEVERITY] (the recordings: the poison varp to 10, then 2 every 30 ticks; acid again puts it back to 10
     * on the same timer).
     */
    private fun acid(p: Player, damage: Int, delay: Int = 1) {
        taken.merge(p, hurt(p, damage, source = xarpus, delay = delay, hitmark = hitmark_groups.poison_damage, veng = false), Int::plus)
        PlayerPoison.raiseSeverity(p, POISON_SEVERITY)
    }

    /**
     * The quarters a tile is in: one, or two on the middle line of a side (the owner's: from the middle tile beside him
     * he sees you whichever of the two he looks at).
     */
    fun quarters(c: CoordGrid): Set<Int> {
        val xs = if (c.x == X + 2) listOf(true, false) else listOf(c.x > X + 2)
        val zs = if (c.z == Y + 2) listOf(true, false) else listOf(c.z > Y + 2)
        return xs.flatMap { e -> zs.map { n -> if (e && n) 0 else if (e) 1 else if (!n) 2 else 3 } }.toSet()
    }

    /** P3: which quarter of the room he's looking at (0 NE, 1 SE, 2 SW, 3 NW). */
    fun quarter(c: CoordGrid): Int {
        val east = c.x > X + 2
        val north = c.z > Y + 2
        return when {
            east && north -> 0
            east -> 1
            !north -> 2
            else -> 3
        }
    }

    private fun turn() {
        val next = nextGaze
        gaze = next
        gazes++
        nextGaze = replay?.gaze(gazes)?.takeIf { it != next } ?: (0..3).filter { it != next }.let { it[rand(it.size)] }
        trace("turn $next")
        gazeAt = t
        recordAttack(xarpus, 25 + next)
        xarpus.resetFaceEntity()
        xarpus.pendingFaceAngle = EntityFaceAngle(STARE_ANGLES[next])
    }

    /** After Xarpus you walk on yourself: past the skeleton (the Dawnbringer) to the exit door. */
    override val walkOn: Boolean = false

    private var searched = false

    override suspend fun opLoc(name: String, at: CoordGrid, op: Int, access: ProtectedAccess): Boolean {
        when (name) {
            "loc.tob_skeleton_with_weapon" -> {
                if (searched) {
                    access.mes("You find nothing else.")
                    return true
                }
                searched = true
                access.player.invAdd(access.player.inv, DAWNBRINGER, 1, strict = false)
                access.mes("You find the Dawnbringer on the skeleton.")
                findLocs("loc.tob_skeleton_with_weapon").firstOrNull { it.first == at }?.let { (_, l) ->
                    val without = dev.openrune.ServerCacheManager.getObject("loc.tob_skeleton_without_weapon".asRSCM(dev.openrune.rscm.RSCMType.LOC))
                    if (without != null) d.locRepo.change(l, without, Int.MAX_VALUE)
                }
                return true
            }
            "loc.tob_dungeon_xarpus_arena_door_exit" -> {
                if (!cleared) return false
                access.mes("You head on to ${TobRoom.VERZIK.label}.")
                d.raids.travel?.invoke(access.player, TobRoom.VERZIK, access)
                return true
            }
        }
        return false
    }

    override fun onCleanup() {
        blockPlayers(CENTRE, 1, false)
    }

    override fun autoTarget(): Npc? = if (phase > 0) xarpus else null

    override val autoStart: CoordGrid
        get() = CoordGrid(3167, 4384, 1)

    override fun barBoss(): Npc? = xarpus

    override fun progress(): TobHud.Bar? {
        val bar = super.progress() ?: return null
        return if (phase == 0) bar.copy(type = TobHud.IMMUNE) else bar
    }

    override fun debug(): String = "xarpus ${xarpus.hitpoints}/$hp phase $phase exhumeds $exhumeds pools ${pools.size} gaze $gaze"

    private companion object {
        const val X = 3168
        const val Y = 4385
        const val SEEN = 1
        const val UNSEEN = 2
        const val COMBAT = "npc.tob_xarpus_combat"
        const val STATIC = "npc.tob_xarpus_static"
        const val FEEDING = "npc.tob_xarpus_feeding"
        const val SOLO_HP = 3750
        const val ENTRY_FIVE_HP = 3400
        const val MAX_PARTY = 5
        const val EXHUMED_OPEN_SOUND = "synth.tob_xarpus_exhumes_open"
        const val EXHUMED_CLOSE_SOUND = "synth.tob_xarpus_exhumes_close"
        const val HEAL_SHOT_SOUND = "synth.tob_xarpus_exhume_health_shots"
        const val SWALLOW_SOUND = "synth.tob_xarpus_swollowing_health"
        const val ACID_FLOOR_SOUND = "synth.tob_xarpus_acid_floor_hit"
        const val ACID_BURN_SOUND = "synth.tob_xarpus_player_acid_burn"
        const val SCREECH_SOUND = "synth.tob_xarpus_damaged_screech"
        const val DEATH_SOUND = "synth.tob_xarpus_death_screech"
        const val DEATH_SOUND_RADIUS = 10

        /** How far his sounds carry: his attack animation's sound reach in the cache. */
        const val SOUND_RADIUS = 7
        const val FIRST_EXHUMED = 8
        const val EXHUMED_LIFE = 11
        const val HEAL_FROM = 3
        const val RISE_AFTER_LAST = 20
        const val MAX_BOUNCES = 2
        const val CYCLE_TICK = 1
        const val CYCLE = 4
        const val FIRST_SPIT = 8
        const val ORB_SPEED = 10
        const val ORB_END_HEIGHT = 270
        const val ORB_SLOPE = 50
        const val SPIT_EVERY = 4
        const val SPIT_LEAVES = 2
        const val SPIT_START = 60
        const val BOUNCE_FLIGHT_BASE = 30
        const val SPIT_START_OFFSET = 32
        const val BOUNCE_START = 15
        const val BOUNCE_SLOPE = 45
        const val DAWNBRINGER = "obj.verzik_special_weapon"
        const val TRAMPLE_TOTAL_MIN = 7
        const val TRAMPLE_TOTAL_MAX = 13
        const val TRAMPLE_HIT_MIN = 3
        const val TRAMPLE_HIT_MAX = 7
        const val TRAMPLE_DELAY = 2
        const val ARENA_MIN_X = 3163
        const val ARENA_MAX_X = 3177
        const val ARENA_MIN_Y = 4380
        const val ARENA_MAX_Y = 4394
        const val SPLAT_MIN = 4
        const val SPLAT_MAX = 9
        const val POOL_MIN = 4
        const val POOL_MAX = 8
        const val POISON_SEVERITY = 10
        /** He screeches on his first cycle at or under 34% of his hitpoints after the heals (tob-recorder: 6 of 6 rooms on the real tick; at 25% all 6 were 2-5 cycles late). */
        const val SCREECH_PCT = 34
        val P3_PRACTICE_TILES = listOf(CoordGrid(3170, 4383, 1), CoordGrid(3168, 4383, 1), CoordGrid(3172, 4383, 1), CoordGrid(3166, 4387, 1), CoordGrid(3174, 4387, 1))
        const val THROW_AFTER = 2

        /** The middle of his pool: solid while he's in it (the owner's). */
        val CENTRE = CoordGrid(X + 2, Y + 2, 1)
        const val GAZE_TICKS = 8

        /**
         * His P3 stare angles by quarter (NE, SE, SW, NW), as the game sends them (12 recorded raids, every turn): not
         * the exact diagonals, SE and NW are 33 off them (1792 and 768).
         */
        val STARE_ANGLES = intArrayOf(1280, 1825, 256, 735)
        const val SCREECH_TICKS = 3
        const val SPIT_BACK_MIN = 50
        const val SPIT_BACK_MAX = 75
        const val SPIT_BACK_GAP = 4
        const val DEATH_B_AT = 1
        const val DEATH_TICKS = 7
        const val DEATH_B_TICKS = 3
        val POOL_END =
            listOf(
                "spotanim.tob_xarpus_acidpool_end_0",
                "spotanim.tob_xarpus_acidpool_end_1",
                "spotanim.tob_xarpus_acidpool_end_2",
                "spotanim.tob_xarpus_acidpool_end_3",
            )
    }
}
