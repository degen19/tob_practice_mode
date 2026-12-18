package org.rsmod.content.raids.tob.bloat

import com.github.michaelbull.logging.InlineLogger
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.types.NpcMode
import dev.openrune.types.aconverted.SpotanimType
import org.rsmod.annotations.InternalApi
import org.rsmod.api.config.Constants
import org.rsmod.api.instances.InstanceSession
import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.content.raids.tob.commands.seesTickCounters
import org.rsmod.content.raids.tob.stunInPlace
import org.rsmod.api.player.hit.modifier.PlayerHitModifier
import org.rsmod.api.player.hit.queueHit
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.random.GameRandom
import org.rsmod.api.repo.world.WorldRepository
import org.rsmod.content.raids.tob.bloat.BloatRules.DOWN_TICKS
import org.rsmod.content.raids.tob.bloat.BloatRules.LOOP
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.util.PathingEntityCommon
import org.rsmod.game.hit.Hit
import org.rsmod.game.hit.HitType
import org.rsmod.game.movement.MoveSpeed
import org.rsmod.map.CoordGrid
import kotlin.math.abs
import kotlin.math.sign
import org.rsmod.routefinder.collision.CollisionFlagMap
import org.rsmod.routefinder.flag.CollisionFlag

/**
 * One Bloat room: his walk, turns, speed, downs, stomp, hands and flies, run on the server tick
 * (ported from verzikSim engine/bloat.js `runBloat`). [tick] runs in the world step, before the
 * NPCs and players move, so it sees everyone where they stood at the end of the last tick - as the
 * game does (NPCs act before players). Hits on him are halved ([land]) unless he is on one
 * of the 32 full-damage ticks of a down.
 *
 * He walks the loop from the moment the room is built; tick 0 (the room's start) is the first tick
 * anyone is inside.
 */
class BloatRoom(
    val session: InstanceSession,
    val npc: Npc,
    val base: CoordGrid,
    private val random: GameRandom,
    private val worldRepo: WorldRepository,
    private val hitModifier: PlayerHitModifier,
    private val collision: CollisionFlagMap,
    max: Int,
    private val southWest: CoordGrid,
    private val northEast: CoordGrid,
) {
    private val logger = InlineLogger()

    var max: Int = max
        private set

    /** The room's hitpoints for the team that came in (set as the room starts). */
    fun resize(hitpoints: Int) {
        max = hitpoints
        npc.baseHitpointsLvl = hitpoints
        npc.hitpoints = hitpoints
    }

    /** Which way round he walks: 1 anticlockwise, -1 clockwise. */
    val heading: Int
        get() = dir

    /** Hands falling: the tick each lands and its room tiles. */
    val falling: List<Pair<Int, List<Pair<Int, Int>>>>
        get() = hands

    /** Where his south-west tile will be [ticks] on if he keeps walking (no turn, no down). */
    fun ahead(ticks: Int): Pair<Int, Int> {
        var k = li
        var war = walkAfterTurn
        repeat(ticks) {
            val next = LOOP[Math.floorMod(k + dir, LOOP.size)]
            val stride = if (speed < 2 || war > 0 || next in BloatRules.CORNERS) 1 else 2
            k = Math.floorMod(k + dir * stride, LOOP.size)
            war = (war - 1).coerceAtLeast(0)
        }
        return LOOP[k]
    }

    /** Downs so far, the walk he's on counting from 1. */
    val walks: Int
        get() = walkN

    private val sight = org.rsmod.routefinder.LineValidator(collision)

    /**
     * Whether he sees a player at room tile (px, py) from his south-west tile (bx, by): the engine's line of sight
     * from his centre tile, stopped by the tank and walls. Fitted to Blert's real solos: from the centre, 13 of 17
     * fly hits had sight and only 4 sighted ticks went without one; from the nearest tile of his 5x5 the same hits
     * came with 71 sighted ticks that had none - the corner and tank-edge spots where players shoot him safely.
     */
    fun sees(bx: Int, by: Int, px: Int, py: Int): Boolean {
        val from = tile(bx + 2, by + 2)
        val to = tile(px, py)
        return sight.hasLineOfSight(from.level, from.x, from.z, to.x, to.z)
    }

    /**
     * Whom his flies go for, fitted tick for tick to the owner's ToB Recorder run (5 Dec, 350 walking and running ticks,
     * 13 off): sight either way between you and the tile of his 5x5 nearest you, seen past the tank's four corner tiles
     * (they stop walking, not his sight). A player under him is always hit (the owner; no swarm flies, the recording
     * shows the hits with no projectile).
     */
    fun fliesSee(bx: Int, by: Int, px: Int, py: Int): Boolean {
        if (under(bx, by, px, py)) return true
        val from = tile(px.coerceIn(bx, bx + BLOAT_SIZE - 1), py.coerceIn(by, by + BLOAT_SIZE - 1))
        val to = tile(px, py)
        val corners = TANK_CORNERS.map { (x, y) -> tile(x, y) }.filter { collision[it.x, it.z, it.level] and CollisionFlag.LOC_PROJ_BLOCKER != 0 }
        for (c in corners) collision.remove(c.x, c.z, c.level, CollisionFlag.LOC_PROJ_BLOCKER)
        try {
            return sight.hasLineOfSight(from.level, from.x, from.z, to.x, to.z) || sight.hasLineOfSight(to.level, to.x, to.z, from.x, from.z)
        } finally {
            for (c in corners) collision.add(c.x, c.z, c.level, CollisionFlag.LOC_PROJ_BLOCKER)
        }
    }

    private fun under(bx: Int, by: Int, px: Int, py: Int) = px in bx until bx + BLOAT_SIZE && py in by until by + BLOAT_SIZE

    /** Teammate bots in this room. */
    val bots = ArrayList<RoomBot>()

    /** Log every tick (self-tests). */
    var log = false

    var t = -1
        private set

    var mode = Mode.Walk
        private set

    // his place on the loop and direction (1 anticlockwise, -1 clockwise); random until a start is set
    private var li = random.of(0, LOOP.size - 1)
    private var dir = if (random.randomBoolean()) 1 else -1
    private var walkT = 0
    private var walkN = 1
    private var turnCd = 0
    private var block = 0
    private var speed = 1
    private var walkAfterTurn = 0
    private var downAt = 0
    private var attackedInDown = false
    private var flipN = 0
    private var below40 = false
    private var handGap = 0
    private var lastHands = emptyList<Pair<Int, Int>>()
    private val hands = ArrayList<Pair<Int, List<Pair<Int, Int>>>>()
    private val inSight = HashMap<Player, Int>()

    /** His SW tile at the end of the tick before last. */
    private var twoBack: Pair<Int, Int>? = null

    private fun cheb(a: Pair<Int, Int>, b: Pair<Int, Int>) = maxOf(kotlin.math.abs(a.first - b.first), kotlin.math.abs(a.second - b.second))
    private var defenceClock = 0

    enum class Mode { Walk, Down }

    /** Down counter: 32 the tick he goes down (32..1 full damage), 0 the tick he steps again; null while he walks. */
    val down: Int?
        get() = if (mode == Mode.Down) DOWN_TICKS - 1 - (t - downAt) else null

    /**
     * Whether a hit landing now does full damage: attacks made on the counter's 32 to 1 do, and a melee hit lands the
     * tick after its swing, so a scythe on 1 lands on 0 (as the stomp lands) at full.
     */
    val fullDamage: Boolean
        get() = down?.let { it in 0..31 } ?: false

    val sw: Pair<Int, Int>
        get() = LOOP[li]

    fun local(c: CoordGrid): Pair<Int, Int> = (c.x - base.x) to (c.z - base.z)

    fun tile(x: Int, y: Int): CoordGrid = base.translate(x, y)

    /** Where he stood on tick 0 (the party's crossing), and which way he walks. */
    fun start(x: Int, y: Int, dir: Int) {
        val k = LOOP.indexOf(x to y)
        if (k < 0) return
        this.dir = dir
        li = k
        npc.telejump(collision, tile(LOOP[li].first, LOOP[li].second))
    }

    /**
     * Players inside the room (past the barriers), 0 hitpoints too: his flies keep landing through the death animation
     * (the owner, as with Sotetseg's maze); the death then moves them out to the spectating spots, off the floor.
     */
    fun entrants(players: Iterable<Player>): List<Player> =
        players.filter { p ->
            val (x, y) = local(p.coords)
            p.coords.level == base.level && BloatRules.inRoom(x, y) && !BloatRules.inTank(x, y)
        }

    val fightOn: Boolean
        get() = t >= 0 && npc.isSlotAssigned && npc.hitpoints > 0

    fun contains(c: CoordGrid): Boolean =
        c.level == southWest.level && c.x in southWest.x..northEast.x && c.z in southWest.z..northEast.z

    /** Living players and bots inside, as of the last tick. */
    fun aliveInside(): Int = lastInside.count { it.hitpoints > 0 && contains(it.coords) && local(it.coords).let { (x, y) -> BloatRules.inRoom(x, y) } }

    private var lastInside = emptyList<Player>()
    private val firstSeen = HashMap<Player, Int>()

    private val losWatch = HashSet<Player>()
    private val losSeen = HashMap<Player, Boolean>()

    /** `::bloat los`: a chat line whenever his sight of you changes (with both tiles), to check his line of sight. */
    fun toggleLos(player: Player) {
        if (!losWatch.add(player)) {
            losWatch.remove(player)
            losSeen.remove(player)
            player.mes("Line-of-sight messages off.")
        } else {
            player.mes("Line-of-sight messages on: you'll see when Bloat starts and stops seeing you (room tiles, his south-west tile).")
        }
    }

    /**
     * Back to the start: full hitpoints and Defence, the room's counters cleared (he keeps patrolling and
     * the room starts again when someone comes in); bots back outside the barrier, restored.
     */
    @OptIn(InternalApi::class)
    fun reset() {
        t = -1
        twoBack = null
        mode = Mode.Walk
        walkT = 0
        walkN = 1
        turnCd = 0
        block = 0
        speed = 1
        walkAfterTurn = 0
        attackedInDown = false
        flipN = 0
        below40 = false
        handGap = 0
        hands.clear()
        inSight.clear()
        firstSeen.clear()
        PASSING.values.removeIf { it === this }
        defenceClock = 0
        if (npc.isSlotAssigned) {
            npc.defenceLvl = npc.baseDefenceLvl
            npc.hitpoints = max
            npc.resetAnim()
        }
        for ((i, rb) in bots.withIndex()) {
            val p = rb.player
            p.clearQueue("queue.hit")
            p.statMap.setCurrentLevel("stat.hitpoints", p.statMap.getBaseLevel("stat.hitpoints"))
            PathingEntityCommon.telejump(p, collision, tile(25, 14 + i % 4))
            rb.clickedBarrier = false
        }
        logger.info { "bloat room reset" }
    }

    fun tick(players: List<Player>) {
        if (!npc.isSlotAssigned || npc.hitpoints <= 0) return
        npc.mode = NpcMode.None
        val inside = entrants(players)
        lastInside = inside
        // before anyone comes in he patrols the loop at a walk, the same way round; the room (its tick
        // counters: walk length, turns, downs, hands, flies) starts from wherever he has got to. Its tick 0 is the
        // party's crossing, the tick before he first sees them inside (he acts before the players move), and his step
        // on it counts as his first (raid recordings: tick 0 the first a player stands inside)
        if (t < 0) {
            if (inside.isEmpty()) {
                val from = LOOP[li]
                li = Math.floorMod(li + dir, LOOP.size)
                walkTo(from, LOOP[li])
                return
            }
            t = 0
            walkT = 1
            turnCd = 1
        }
        t++
        firstSeen.keys.retainAll(inside.toSet())
        for (p in inside) firstSeen.putIfAbsent(p, t)
        val replay = org.rsmod.content.raids.tob.solo.RoomReplayHooks.bloat
        if (replay != null) {
            if (t == 1) replay.start?.let { (x, y, d) -> start(x, y, d) }
            replay.bar(t - 1)?.let { bar -> npc.hitpoints = ((max * bar + 159) / 160).coerceIn(1, max) }
            repeat(replay.splats(t - 1)) {
                if (fullDamage) attackedInDown = true
                if (npc.hitpoints * 100 < max * 40) {
                    if (!below40) {
                        below40 = true
                        flipN = 0
                    }
                    flipN++
                }
            }
        }
        val seenFrom = sw

        // ---- him
        if (++defenceClock % BloatRules.DEFENCE_REGEN_TICKS == 0 && npc.defenceLvl < npc.baseDefenceLvl) npc.defenceLvl++
        // the hands' countdown holds through a down and runs on as he gets up (tob-recorder: the first fall after a down
        // is the last before it plus its gap plus 32, 46 of 46)
        if (mode == Mode.Down && t - downAt >= DOWN_TICKS) {
            mode = Mode.Walk
            walkT = 0
            walkN++
        }
        if (mode == Mode.Walk) {
            walkT++
            turnCd++
            if (block > 0) block--
            val pct = npc.hitpoints * 100 / max
            val want = if (pct >= 60) 1 else if (pct >= 40) 2 else if (flipN % 2 == 0) 2 else 1
            // a speed change at 60% / 40% stops a down for 5 ticks; the flips below 40% don't
            if (want != speed) {
                if (pct >= 40) block = BloatRules.BLOCK
                speed = want
            }
            // a whitelisted player's set turn: none before it, then on it whatever the cooldown, and as rolled after it
            val turnNow =
                if (replay != null) {
                    (replay.turns(t) && turnCd >= BloatRules.TURN_CD).also { if (replay.turns(t) && !it) println("bloatrule t$t turn refused: cooldown $turnCd") }
                } else if (turnAt > 0 && walkT <= turnAt) walkT == turnAt else turnCd >= BloatRules.TURN_CD && random.of(1000) < BloatRules.TURN_PER_MILLE
            if (turnNow) {
                dir = -dir
                turnCd = 0
                block = BloatRules.BLOCK
                walkAfterTurn = BloatRules.WALK_AFTER_TURN
            }
            // he goes down on a tick he doesn't step (the real game: his last step, then the down animation on
            // the first tick he stands still), so the decision comes before the step
            // after a down he was hit in, never before his 35th step and at the latest on his 47th, as on his first walk
            // (raid recordings 53 walks 35 to 47; Blert 168 later walks, none on 34, 22 past 41)
            val window = if (walkN == 1) 39..46 else if (!attackedInDown) 38..45 else 35..46
            val walked = walkT - 1
            var goDown = false
            if (block == 0) {
                // a whitelisted player's set down: never before it, on it unless a turn or speed change holds him up
                if (downOn > 0) goDown = walkT >= downOn
                else if (walked > window.last) goDown = true
                else if (walked >= window.first && (if (replay != null) replay.downs(t) else random.of(4) == 0)) goDown = true
            }
            if (replay != null && replay.downs(t) && !goDown) println("bloatrule t$t down refused: block $block walked $walked window $window")
            if (!goDown) {
                val from = LOOP[li]
                li = Math.floorMod(li + dir * stride(), LOOP.size)
                walkTo(from, LOOP[li])
                if (walkAfterTurn > 0) walkAfterTurn--
            }
            if (pct < 90) {
                if (handGap <= 0) {
                    dropHands()
                    handGap = if (pct >= 40) 6 else 4
                }
                handGap--
            }
            if (replay != null) println("bloattrace t$t ${LOOP[li].first},${LOOP[li].second} walk spd$speed hp ${npc.hitpoints}/$max${if (goDown) " DOWN" else ""}")
            if (goDown) {
                mode = Mode.Down
                downAt = t
                attackedInDown = false
                npc.anim(DOWN_SEQ)
                logger.debug { "bloat t$t down (walk $walkN, $walkT ticks)" }
            }
        } else if (t - downAt == BloatRules.STOMP_HIT) {
            npc.defenceLvl = npc.baseDefenceLvl
            val (bx, by) = sw
            for (p in inside) {
                shake(p)
                if (!local(p.coords).let { (x, y) -> sees(bx, by, x, y) }) continue
                // no npc behind it, so vengeance doesn't go off (the owner); still capped as it's queued
                val stomp = if (entry) random.of(BloatRules.STOMP_MIN / 2, BloatRules.STOMP_MAX / 2) else random.of(BloatRules.STOMP_MIN, BloatRules.STOMP_MAX)
                p.queueHit(BloatRules.STOMP_HIT_DELAY, HitType.Typeless, minOf(stomp, p.hitpoints), hitModifier)
            }
        }

        // the tick counter over him: ticks walked (the tick he goes down still shows his walk count), then
        // while down 32 (first full-damage tick) to 1 (2 is the stomp, its damage lands on 1) and 0 as he gets up.
        // Off by default, walking or down: it shows only when someone inside has it on (::tick counters, whitelisted;
        // the owner 12/5, 12/8) - overhead text is everyone's, so it shows for the room
        val walking = mode == Mode.Walk || t == downAt
        if (inside.any { it.seesTickCounters() }) npc.say(if (walking) "$walkT" else "${down}")

        // ---- hands landing (the shadows fell 3 ticks ago)
        val landing = hands.filter { it.first == t }
        hands.removeAll(landing.toSet())
        for ((_, tiles) in landing) {
            for (p in inside) {
                if (local(p.coords) !in tiles) continue
                p.queueHit(npc, 1, HitType.Typeless, random.of(BloatRules.HAND_MIN, BloatRules.HAND_MAX), hitModifier)
                p.stunInPlace(BloatRules.HAND_STUN)
                p.spotanim(STUN_SPOT)
            }
        }

        // ---- flies while he walks (below): walking, from where his step this tick put him; running (2 tiles this tick or
        // last), from where he stood two ticks back (the owner's ToB Recorder run: each fits every tick of its own)
        val now = sw
        val ran = cheb(now, seenFrom) >= 2 || (twoBack?.let { cheb(seenFrom, it) >= 2 } ?: false)
        val (bx, by) = if (ran) twoBack ?: seenFrom else now
        twoBack = seenFrom
        for (p in players) {
            val (x, y) = local(p.coords)
            val sees = (mode == Mode.Walk || t == downAt) && t >= FIRST_FLIES && p in inside && fliesSee(bx, by, x, y)
            if (sees) inSight[p] = (inSight[p] ?: 0) + 1 else inSight.remove(p)
            if (p in losWatch) {
                val was = losSeen[p] ?: false
                if (sees != was) {
                    losSeen[p] = sees
                    p.mes(if (sees) "Bloat can see you at ($x,$y) - he's at (${bx},${by})." else "Bloat lost sight of you at ($x,$y) - he's at (${bx},${by}).")
                }
            }
        }
        // the tick he goes down too (raid recordings: swarms on all 21 downs with swarms the tick before, none the tick
        // after; 28 of 31 on players not stalling hit the next tick), but none on the tick he first sees the party in
        // (the first swarm 2 ticks after the crossing in 20 rooms, never sooner)
        if (inSight.isNotEmpty()) {
            // every tick he walks, flies at everyone he sees; as one lands, if another player is in that one's line of
            // sight it passes on to them too, else nothing more (the owner)
            for (p in inSight.keys.toList()) {
                val (px, py) = local(p.coords)
                logger.info { "bloat flies t$t on ${p.username} at $px,$py from B$bx,$by (sight ${inSight[p]} ticks)" }
                fly(p, fliesFrom(npc.coords, p.coords), FLY_TICKS, swarm = !under(bx, by, px, py), passes = true)
            }
        }
    }

    private fun flyDamage(p: Player): Int {
        val roll = if (entry) random.of(1, ENTRY_MAX_FLIES) else random.of(BloatRules.MIN_FLIES, BloatRules.MAX_FLIES)
        return if (p.overheadIcon == Constants.overhead_protect_from_missiles) roll * 3 / 4 else roll
    }

    /** A swarm from [from] onto [p], hitting [ticks] later; one of his own [passes] on from [p] as it lands. */
    private fun fly(p: Player, from: CoordGrid, ticks: Int, swarm: Boolean = true, passes: Boolean = false) {
        // Normal: 10-20 (the raid recordings: 1,600 hits on Protect from Missiles land 7-15, 9 and 12 twice as often -
        // 3/4 of 10-20 rounded down)
        val dmg = flyDamage(p)
        // the swarm drifts across the floor upright from his side facing you, sent from that tile (recordings)
        if (swarm) worldRepo.projAnim(
            org.rsmod.game.proj.ProjAnim(FLIES_PROJ.asRSCM(RSCMType.SPOTANIM), 0, 0, 0, ticks * 30, 0, FLIES_START_OFFSET, 0, -(p.slotId + 1), from, p.coords),
        )
        p.spotanim(FLIES_SPOT, delay = ticks * 30)
        worldRepo.soundArea(p.coords, FLIES_SOUNDS[random.of(0, FLIES_SOUNDS.size - 1)], radius = FLIES_SOUND_RADIUS)
        // one sent on the tick he first sees them in (they came through the barrier the tick before) lands nothing (raid
        // recordings, 34 players coming in after the room started: no hit the tick after it in 34)
        if (passes && firstSeen[p] == t) return
        // vengeance-proof, as the stomp; rolled as they're sent and queued until the swarm lands a tick later, a stalled
        // player's held with the rest of their queue until the stall ends. A phoenix necklace going off clears them all,
        // held and in flight, this tick's swarm too (the owner; raid recordings: a swarm sent on a proc's tick lands
        // nothing, 44 of 44; 250 of 254 stall releases with a necklace on set it off)
        // a player whose turn this tick has gone by counts the queue down from next tick, so a pass lands a tick later on
        // its own (raid recordings: a lone pass hits the tick after it's sent or the one after, 8 and 8 of 19)
        val hit = p.queueHit(ticks + 1, HitType.Typeless, minOf(dmg, p.hitpoints), hitModifier)
        if (passes) PASSING[hit] = this
    }

    /**
     * His flies' hit on [p] has landed: they pass on from [p] on that tick (the raid recordings: 475 of 551 passes from
     * a lone player go out on the tick that player's hit shows, a Lunar stall's held hits included).
     */
    internal fun landed(p: Player, hit: Hit) {
        if (PASSING.remove(hit) === this) passFlies(p, lastInside)
    }

    /** The flies landing on [p] pass on to another player in [p]'s line of sight (one, at random), if there is one. */
    private fun passFlies(p: Player, room: Collection<Player>) {
        if (!p.isSlotAssigned || mode != Mode.Walk) return
        val (ax, ay) = local(p.coords)
        val to = room.filter { r -> r !== p && r.isSlotAssigned && local(r.coords).let { (rx, ry) -> sight.hasLineOfSight(base.level, base.x + ax, base.z + ay, base.x + rx, base.z + ry) } }
            .randomOrNull(random) ?: return
        fly(to, p.coords, PASS_TICKS)
    }

    /**
     * The stomp's screen shake: a random jitter both ways (no sway) through the counter's 2, 1 and 0, about twice the
     * size the 6 we had was (a real clip: a pixel or two each frame; the owner has it last a tick past the 1).
     */
    private fun shake(p: Player) {
        org.rsmod.api.player.output.Camera.camShake(p, org.rsmod.api.player.output.CamShakeAxis.LEFT_RIGHT, SHAKE_RANDOM, 0, 0)
        org.rsmod.api.player.output.Camera.camShake(p, org.rsmod.api.player.output.CamShakeAxis.UP_DOWN, SHAKE_RANDOM, 0, 0)
        worldQueues?.add(SHAKE_TICKS) { if (p.isSlotAssigned) org.rsmod.api.player.output.Camera.camShakeResetAll(p) }
    }

    /** The walk tick (the counter over him) he turns on and the one he goes down on, set by a whitelisted player (0: rolled). */
    var turnAt = 0
    var downOn = 0

    /** Entry mode: flies hit up to 8 and the stomp 20 to 40 (Normal: 20, and 40 to 80). */
    var entry = false

    /** Set by the room's owner: the world queue, for timed effects. */
    var worldQueues: org.rsmod.game.queue.WorldQueueList? = null

    private fun List<Player>.randomOrNull(random: GameRandom): Player? = if (isEmpty()) null else this[random.of(0, size - 1)]

    /**
     * Tiles he covers this tick. Blert: a run never carries him round a corner (he stops on it, then runs on down the
     * next side), and after turning back he walks three steps before he runs again.
     */
    private fun stride(): Int {
        if (speed < 2 || walkAfterTurn > 0) return 1
        return if (LOOP[Math.floorMod(li + dir, LOOP.size)] in BloatRules.CORNERS) 1 else 2
    }

    private fun walkTo(from: Pair<Int, Int>, to: Pair<Int, Int>) {
        npc.routeDestination.clear()
        val steps = maxOf(kotlin.math.abs(to.first - from.first), kotlin.math.abs(to.second - from.second))
        if (steps >= 2) {
            val mid = LOOP[Math.floorMod(li - dir, LOOP.size)]
            npc.routeDestination.add(tile(mid.first, mid.second))
        }
        npc.routeDestination.add(tile(to.first, to.second))
        npc.moveSpeed = if (steps >= 2) MoveSpeed.Run else MoveSpeed.Walk
        npc.runsAsSlide = true
        npc.forcedRoute = true
    }

    private fun dropHands() {
        val cur = ArrayList<Pair<Int, Int>>()
        for ((cx, cy) in BloatRules.HAND_POINTS) {
            var x = random.of(cx - 2, cx + 2)
            var y = random.of(cy - 2, cy + 2)
            if ((x to y) !in lastHands && (x to y) !in cur) {
                cur += x to y
                continue
            }
            val ox = x
            val oy = y
            var n = 0
            do {
                x = random.of(ox - 1, ox + 1)
                y = random.of(oy - 1, oy + 1)
                n++
            } while ((!BloatRules.handOk(x, y) || (x == ox && y == oy)) && n < 50)
            if (n < 50 && (x to y) !in lastHands && (x to y) !in cur) cur += x to y
        }
        lastHands = cur
        val tiles = cur.map { (x, y) -> (x + 8) to (y + 8) }
        hands += (t + BloatRules.HAND_FALL) to tiles
        for ((i, xy) in tiles.withIndex()) {
            worldRepo.spotanimMap(SpotanimType(FLESH[i % FLESH.size].asRSCM(RSCMType.SPOTANIM)), tile(xy.first, xy.second))
        }
    }

    /**
     * A hit landing on him: halved per hitsplat (rounded down) unless he's on a full-damage tick of a
     * down. Below 40% each player's hitsplat flips his speed; a thrall's doesn't (raid recordings, a lone splat on a
     * walking tick: 7 of 7 players' flipped it, 1 of 26 thralls').
     */
    fun land(damage: Int, byPlayer: Boolean = true): Int {
        val full = fullDamage
        if (full) attackedInDown = true
        val dealt = if (full) damage else damage / 2
        val after = npc.hitpoints - dealt
        if (after * 100 < max * 40) {
            if (!below40) {
                below40 = true
                flipN = 0
            }
            if (byPlayer) flipN++
        }
        return dealt
    }

    /**
     * Where his flies leave from (the raid recordings, 1,519 swarms): his side facing [target] - the one across the
     * longer way from his middle - at its middle tile, one tile toward [target] along that side.
     */
    private fun fliesFrom(sw: CoordGrid, target: CoordGrid): CoordGrid {
        val dx = target.x - (sw.x + 2)
        val dz = target.z - (sw.z + 2)
        return if (abs(dx) > abs(dz)) {
            sw.translate(if (dx > 0) 4 else 0, 2 + dz.sign)
        } else {
            sw.translate(2 + dx.sign, if (dz > 0) 4 else 0)
        }
    }

    private companion object {
        const val DOWN_SEQ = "seq.tob_bloat_sleep"
        const val FLIES_SPOT = "spotanim.tob_bloat_flies_small"
        val FLIES_SOUNDS =
            listOf(
                "synth.tob_bloat_flies_attack_1",
                "synth.tob_bloat_flies_attack_2",
                "synth.tob_bloat_flies_attack_3",
                "synth.tob_bloat_flies_attack_4",
                "synth.tob_bloat_flies_attack_5",
                "synth.tob_bloat_flies_attack_6",
            )
        const val FLIES_SOUND_RADIUS = 10
        const val FLIES_PROJ = "spotanim.tob_bloat_flies_large"
        const val FLIES_START_OFFSET = 12
        val TANK_CORNERS = listOf(13 to 13, 18 to 13, 13 to 18, 18 to 18)
        const val BLOAT_SIZE = 5
        const val FLY_TICKS = 1
        const val FIRST_FLIES = 2
        const val PASS_TICKS = 1
        const val ENTRY_MAX_FLIES = 8
        const val SHAKE_RANDOM = 12
        const val SHAKE_TICKS = 3
        const val STUN_SPOT = "spotanim.tob_bloat_stunned"
        val FLESH =
            listOf(
                "spotanim.tob_bloat_falling_flesh1",
                "spotanim.tob_bloat_falling_flesh2",
                "spotanim.tob_bloat_falling_flesh3",
                "spotanim.tob_bloat_falling_flesh4",
            )
    }
}

/** His own swarms' hits still on their way, by the room that sent them (each passes on as it lands). */
private val PASSING = java.util.IdentityHashMap<Hit, BloatRoom>()

/** A hit has landed on [p]: if it was one of his swarms', its flies pass on. */
fun bloatHitLanded(p: Player, hit: Hit) {
    PASSING[hit]?.landed(p, hit)
}

/** A teammate in a Bloat room. */
class RoomBot(val player: Player) {
    var clickedBarrier = false
}
