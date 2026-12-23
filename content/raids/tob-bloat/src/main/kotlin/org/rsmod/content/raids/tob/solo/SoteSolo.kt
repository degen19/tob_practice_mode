package org.rsmod.content.raids.tob.solo

import dev.openrune.rscm.RSCM.asRSCM
import org.rsmod.api.instances.InstanceSession
import org.rsmod.api.player.lockOverheads
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.output.soundSynth
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.content.raids.tob.bloat.sote.SoteRules
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.hit.Hit
import org.rsmod.game.loc.LocAngle
import org.rsmod.game.loc.LocInfo
import org.rsmod.game.loc.LocShape
import org.rsmod.map.CoordGrid

/**
 * Sotetseg, solo (3000 hitpoints).
 *
 * - She attacks every 5 ticks from tick 6: a magic orb at you (solo it's always magic) that lands 7 ticks later for up to 50,
 *   nothing on the right prayer - an orb taken off prayer knocks your overheads off for 5 ticks; or, if you're beside
 *   her, half the time a horn lunge (up to 45, 40% off on Protect from Melee). Every 11th orb is the death ball: her
 *   next attack is skipped and it lands where her third would (70 in a solo).
 * - At 66.6% and 33.3% the maze: she goes still, and 3 ticks later you're taken to the Shadow Realm - you're the chosen
 *   one in a solo. The path is lit under you; walk it (or not - nothing hurts you there but the realm itself, 1-3
 *   every 7 ticks) and leave by the portal at the top. Above, only the tile you stand on below glows.
 * - A solo (Entry stats too: they change hitpoints, not the maze): someone has to run the maze above for it to
 *   clear, so the portal puts you back at its start
 *   and you run it as if you weren't chosen: the path isn't shown (players screenshot it below) and each tick on a
 *   tile off it hurts (the sim's maze hit for your hitpoints, 16 to 22, never more than you have). She wakes (Defence back to full, attacking at once) at the start of
 *   the next 4-tick cycle once you're off the top: off on a 4, she's attackable on the 1 after.
 *   Back on the maze after reaching the top holds her (she wakes only with nobody on it as a cycle ends). Past the
 *   third row a red tornado follows the path from its start at walking pace and hurts 30-40 in its 3x3 each tick.
 * - The maze procs on the landing of the hit that brings her to the threshold; you're held still until the
 *   teleport 3 ticks later. Every 11th orb (melees don't count, mazes don't reset it) is the death ball.
 * - A spell splashing on her before her first attack of the room flinches her: that attack comes no sooner than the
 *   caster's attack speed / 2 (rounded down) after the splash's retaliation, the tick after the cast: a barrage
 *   splashed on tick 5 puts it on 8, not 6 (the owner, 18 Dec). Once she's in combat (mazes and wakes too) it doesn't
 *   move her.
 */
class SoteSolo(owner: Player, session: InstanceSession, d: SoloDeps, origin: CoordGrid, copyBase: CoordGrid) :
    SoloRoom(TobRoom.SOTETSEG, owner, session, d, origin, copyBase) {
    override val entry = CoordGrid(3279, 4305, 0)
    override val deadSpots = listOf(CoordGrid(3270, 4313, 0), CoordGrid(3270, 4314, 0), CoordGrid(3289, 4313, 0), CoordGrid(3289, 4314, 0))
    override val chest = CoordGrid(3283, 4302, 0) to LocAngle.North

    override fun inArena(c: CoordGrid): Boolean = (c.level == 0 && c.x in 3268..3292 && c.z in 4308..4340) || (c.level == 3 && c.x in 3340..3380 && c.z in 4300..4340)

    private lateinit var sote: Npc
    private var nextAttack = FIRST_ATTACK
    private var attacking = false
    private var held: Player? = null
    private val downSince = HashMap<Player, Int>()
    private var orbs = 0
    private var skip = false
    private var epoch = 0
    private var mazes = 0
    private var dead = -1

    /** The current maze: the path's tiles (columns by row, row 0 the first one you step on) and its state. */
    private var maze: Array<BooleanArray>? = null
    private var mazeAt = -1
    private var under = false
    private var crossed = -1

    /** Who the current maze sent to the Shadow Realm. */
    private var chosen: Player? = null

    private val lit = ArrayList<LocInfo>()

    /** The maze's path in walking order (column, row), and the tornado that follows it once someone is past row 3. */
    private val path = ArrayList<Pair<Int, Int>>()
    private var tornado: Npc? = null
    private var tornadoStep = 0
    private var tornadoAt = 0 to 0
    private var glow: Pair<Pair<Int, Int>, LocInfo>? = null

    /** The maze floor in the room (by column, row): plain between mazes, dark while one is on. */
    private val floor = HashMap<Pair<Int, Int>, LocInfo>()
    private var triggered: Pair<Int, Int>? = null

    override fun build() {
        crossPractice = false
        clearShark()
        nextAttack = FIRST_ATTACK
        attacking = false
        held = null
        downSince.clear()
        orbs = 0
        skip = false
        mazes = 0
        dead = -1
        endMaze(quiet = true)
        floor.clear()
        paintFloor(PLAIN)
        sote = spawn(IDLE, CoordGrid(X, Y, 0), bossHp(HP, ENTRY_HP, 1))
        // nobody walks under Sotetseg
        blockPlayers(CoordGrid(X, Y, 0), SIZE, true)
    }

    override fun onStart() {
        val hp = bossHp(HP, ENTRY_HP, teamSize())
        sote.baseHitpointsLvl = hp
        sote.hitpoints = hp
    }

    /** The tomato's Maze: the maze is live below with its path lit, for running or skipping it without anyone above. */
    private var crossPractice = false

    /** The shark by her south-west corner for the Maze practice's click-pathing: it can be clicked, never taken. */
    private var practiceShark: org.rsmod.game.obj.Obj? = null

    fun holdsShark(obj: org.rsmod.game.obj.Obj): Boolean = obj === practiceShark

    val mazePractice: Boolean
        get() = crossPractice

    fun practiceMaze(access: ProtectedAccess) {
        practiceStart(access, MAZE_PRACTICE_TILES) {
            crossPractice = true
            sote.hitpoints = maze1
            startMaze()
            val team = (1 + helpers.count { it.isSlotAssigned && contains(it.coords) }).coerceIn(1, 5)
            practiceShark = d.objRepo.add(SoteRules.SHARK, at(SoteRules.CROSS_X, SoteRules.SHARK_Y.getValue(team)), Int.MAX_VALUE)
        }
    }

    private fun clearShark() {
        practiceShark?.let { d.objRepo.del(it) }
        practiceShark = null
    }

    override fun floor(npc: Npc): Int? {
        if (npc !== sote) return null
        if (dead >= 0) return 0
        // the hit that procs a maze stops at its threshold
        if (maze != null) return if (mazes == 1) maze1 else maze2
        return when (mazes) {
            0 -> maze1
            1 -> maze2
            else -> 1
        }
    }

    /** Her mazes come at two thirds and one third of her hitpoints. */
    private val maze1: Int
        get() = sote.baseHitpointsLvl * 2 / 3

    private val maze2: Int
        get() = sote.baseHitpointsLvl / 3

    override fun land(npc: Npc, hit: Hit): Int? {
        if (npc !== sote) return null
        if (maze != null || dead >= 0) return 0
        // the maze procs on the landing of the hit that takes her to the threshold (the floor holds her there)
        val threshold = when (mazes) {
            0 -> maze1
            1 -> maze2
            else -> return null
        }
        if (sote.hitpoints - hit.damage <= threshold) startMaze()
        return null
    }

    override fun splashed(npc: Npc, by: Player, attackSpeed: Int) {
        if (npc !== sote || attacking || maze != null || dead >= 0) return
        // cast on tick t - 1 (the room has stepped on): her retaliation is the tick after, the flinch's cooldown from it
        nextAttack = maxOf(nextAttack, t + attackSpeed / 2)
    }

    /** The world clock: the maze's timings run on it so a hit landing before or after the room's tick agrees. */
    private val now: Int
        get() = d.mapClock.cycle

    /**
     * Overkilled she dies on the killing hit's tick, else on the room's next step ([overkilled]; tob-recorder, 22 rooms:
     * death animation with the killing splat 15 of 15, a tick on 7 of 7; gone 3 ticks after it either way).
     */
    override fun late() {
        if (t > 0 && dead < 0 && maze == null && sote.hitpoints <= 1 && overkilled(sote)) die(t - 1)
    }

    private fun die(at: Int) {
        dead = at
        sote.hitpoints = 0
        sote.anim(DEATH_SEQ)
        sound(DEATH_SOUND, real(sote.coords), DEATH_SOUND_RADIUS)
        mes("Sotetseg is dead.")
    }

    override fun step() {
        // he turns on room tick 0, as in the game: ToB QoL starts Sotetseg on it
        if (t == 0) transmog(sote, COMBAT)
        for (p in listOf(owner) + helpers) if (down(p)) downSince.putIfAbsent(p, t) else downSince.remove(p)
        if (dead >= 0) {
            if (t - dead == DEATH_SEQ_TICKS) despawn(sote)
            if (t - dead == DEATH_TICKS) {
                cleared = true
                blockPlayers(CoordGrid(X, Y, 0), SIZE, false)
                mes("The way on is open: go back out through the barrier for Xarpus.")
            }
            return
        }
        if (maze != null) {
            mazeTick()
            if (maze != null) return
        }
        val hp = sote.hitpoints
        if ((mazes == 0 && hp <= maze1) || (mazes == 1 && hp <= maze2)) {
            startMaze()
            return
        }
        if (hp <= 1) {
            die(t)
            return
        }
        // her pick fell on a player dying: she waits out their death and attacks as it ends (the raid recordings)
        val waited = held?.also { h ->
            if (dying(h)) return
            held = null
            nextAttack = t
        }
        if (t >= nextAttack) {
            nextAttack = t + ATTACK_EVERY
            // a random player in her reach (the sim): anyone above the maze, not back on the entrance platform, the
            // dying too; just down (hit the tick before) they're still hers to throw at, their death not yet started
            val reach = above().filter { real(it.coords).z >= OVER_Y }
            val dying = (listOf(owner) + helpers).filter { dying(it) && real(it.coords).z >= OVER_Y }
            val fresh = (listOf(owner) + helpers).filter { down(it) && downSince[it] == t && real(it.coords).z >= OVER_Y }
            val pick = (reach + fresh + dying).randomOrNull()
            // a pick more than 10 tiles off holds her swing and she picks again the next tick (tob-recorder: every first
            // swing on tick 6 at a pick 10 tiles off as the tick began, 23 of 23; 12-14 21:24 held on picks 12 off on
            // ticks 6 and 7, swung on 8 at one 8 off)
            if (pick != null && pick !in dying && pick !in fresh && tooFar(pick)) {
                nextAttack = t + 1
                return
            }
            attacking = true
            // a skip after her death ball takes the tick whoever she'd have picked
            if (pick != null && pick in dying && !skip) {
                held = pick
                return
            }
            // with nobody else in reach as their death ends she throws at the one she waited on (the recordings, 5 of 5)
            (pick ?: waited?.takeIf { it.isSlotAssigned && contains(it.coords) })?.let { attack(it) }
        }
    }

    private fun tooFar(p: Player): Boolean = real(p.coords).let { c -> boxDist(c.x, c.z, X, Y, X + SIZE - 1, Y + SIZE - 1) > ATTACK_REACH }

    /** Down in the arena above since an earlier tick and not yet out of it: their death playing out. */
    private fun dying(p: Player): Boolean = down(p) && (downSince[p] ?: t) < t

    private fun down(p: Player): Boolean =
        p.isSlotAssigned && p !in fallen && p.hitpoints <= 0 && p.coords.level == 0 && contains(p.coords) && inArena(real(p.coords)) &&
            !org.rsmod.api.player.PracticeSettings.noDeaths(p)

    /** The party in the room above (not in the Shadow Realm). */
    private fun above(): List<Player> = party().filter { it.coords.level == 0 }

    /** Everyone in the fight during a maze: the arena's party and anyone still on the maze's start, south of its bounds. */
    private fun mazeParty(): List<Player> =
        (listOf(owner) + helpers).filter { it in party() || (it.isSlotAssigned && it !in fallen && it.hitpoints > 0 && contains(it.coords) && real(it.coords) == RETURN) }

    /* ---- her attacks */

    private fun attack(p: Player) {
        val here = real(p.coords)
        if (skip) {
            skip = false
            return
        }
        sote.facePlayer(p)
        val adjacent = boxDist(here.x, here.z, X, Y, X + SIZE - 1, Y + SIZE - 1) == 1
        if (adjacent && chance(0.5)) {
            sote.anim(MELEE_SEQ)
            recordAttack(sote, 7)
            val roll = rand(0, MELEE_MAX)
            val e = epoch
            later(1 + HIT_LAG) {
                val q = p.takeIf { it in party() } ?: return@later
                if (e != epoch) return@later
                // rolled on whoever was in reach as she swung: stepping away doesn't dodge it (the owner)
                hurt(q, if (prays(q, "melee")) roll * 6 / 10 else roll, source = sote)
            }
            return
        }
        sote.anim(ORB_SEQ)
        orbs++
        if (orbs % DEATH_BALL_EVERY == 0) {
            recordAttack(sote, 9)
            sound(DEATH_BALL_SOUND, real(sote.coords), SOUND_RADIUS)
            deathBall(p)
            return
        }
        recordAttack(sote, 8)
        sound(ORB_SOUND, real(sote.coords), ORB_SOUND_RADIUS, delay = ORB_SOUND_DELAY)
        // her main orb at the player she's attacking is always magic (the ranged orbs go to the rest of a team)
        val magic = true
        val lands = projLanding(if (magic) "spotanim.tob_sotetseg_maging" else "spotanim.tob_sotetseg_ranging", p, ORB_TICKS, SoteRules.ORB_PROJ)
        val roll = rand(0, ORB_MAX)
        val prayer = if (magic) "magic" else "missiles"
        val e = epoch
        later(lands + HIT_LAG) {
            val q = p.takeIf { it in party() } ?: return@later
            if (e != epoch) return@later
            orbHits(q, prayer, roll)
        }
        // the tick before it lands it splits to half the team's size of others at random (a duo or trio one, 4s and 5s
        // two: one ranged and one magic orb)
        later(lands - 1 + HIT_LAG) {
            if (e != epoch || p !in party()) return@later
            val from = real(p.coords)
            val others = above().filter { it !== p }.shuffled().take((1 + helpers.size).coerceIn(1, MAX_TEAM) / 2)
            val styles = if (chance(0.5)) listOf("missiles", "magic") else listOf("magic", "missiles")
            for ((j, q) in others.withIndex()) {
                val style = styles[j]
                val to = real(q.coords)
                val flight = if (style == "missiles") SPLIT_RANGE_FLIGHT else SPLIT_MAGE_BASE + SPLIT_MAGE_TILE * maxOf(SPLIT_MAGE_MIN, kotlin.math.abs(from.x - to.x), kotlin.math.abs(from.z - to.z))
                val spot = if (style == "missiles") "spotanim.tob_sotetseg_ranging" else "spotanim.tob_sotetseg_maging"
                projTiles(spot, from, to, delay = SPLIT_DELAY + flight, speed = 0, startHeight = SoteRules.ORB_PROJ.endHeight, endHeight = SoteRules.ORB_PROJ.endHeight, target = q, start = SPLIT_DELAY)
                val r = rand(0, ORB_MAX)
                later((SPLIT_DELAY + flight + 29) / 30) {
                    if (e == epoch && q in party()) orbHits(q, style, r)
                }
            }
        }
    }

    /** An orb landing on [q]: nothing on the right prayer, else the roll and their overheads off for a while. */
    private fun orbHits(q: Player, prayer: String, roll: Int) {
        q.soundSynth(ORB_HIT_SOUND)
        if (prays(q, prayer)) {
            hurt(q, 0, source = sote)
            return
        }
        hurt(q, roll, source = sote)
        q.lockOverheads(PRAYER_OFF)
    }

    /** A projectile from her centre tile (the game fires hers from the tile, not from her) at [p], drawn as [proj]. */
    private fun projLanding(spot: String, p: Player, ticks: Int, proj: SoteRules.Proj): Int {
        val src = sote.coords.translate(SIZE / 2, SIZE / 2)
        val pa = org.rsmod.game.proj.ProjAnim(
            spotanim = spot.asRSCM(dev.openrune.rscm.RSCMType.SPOTANIM),
            startHeight = proj.startHeight,
            endHeight = proj.endHeight,
            startTime = proj.delay,
            endTime = proj.end,
            angle = proj.angle,
            progress = proj.progress,
            sourceIndex = SoteRules.TILE_FIRED,
            targetIndex = -(p.slotId + 1),
            startCoord = src,
            endCoord = p.coords,
        )
        d.worldRepo.projAnim(pa)
        return ticks
    }

    private fun deathBall(p: Player) {
        skip = true
        val lands = projLanding("spotanim.tob_sotetseg_sharedattack", p, DEATH_BALL_TICKS, SoteRules.BALL_PROJ)
        val e = epoch
        val team = party().size.coerceIn(1, 5)
        later(lands + HIT_LAG) {
            if (e != epoch) return@later
            // shared by everyone up in the room: each takes the share for the team's size and how many are there (the sim)
            val all = above().ifEmpty { return@later }
            val share = DEATH_BALL_SHARES.getValue(team)[all.size.coerceAtMost(team)] ?: DEATH_BALL_SOLO
            for (q in all) {
                if (q === p) q.spotanim("spotanim.tob_sotetseg_sharedattack_impact")
                q.soundSynth(DEATH_BALL_HIT_SOUND)
                hurt(q, if (entryMode) DEATH_BALL_ENTRY * 2 * share / DEATH_BALL_SOLO else share, source = sote)
            }
        }
    }

    /* ---- the maze */

    private fun startMaze() {
        held = null
        mazes++
        epoch++
        skip = false
        mazeAt = now
        recordEvent(130, "\"soteMaze\":{\"maze\":${mazes - 1}}")
        under = false
        crossed = -1
        transmog(sote, IDLE)
        sote.resetFaceEntity()
        sote.anim(ORB_SEQ)
        maze = roll()
        paintFloor(DARK)
        if (crossPractice) {
            mazeAt = now - TELEPORT - 1
            for ((x, y) in path) {
                floor.remove(x to y)?.let { delLoc(it) }
                floor[x to y] = loc(LIT, CoordGrid(OVER_X + x, OVER_Y + y, 0), shape = LocShape.GroundDecor)
            }
            return
        }
        // one player, at random, is taken to the Shadow Realm; everyone is held where they stand until the teleport
        chosen = above().randomOrNull()
        for (q in above()) {
            q.frozen = true
            q.routeDestination.clear()
            q.anim("seq.human_teleport_other_impact")
        }
        chosen?.mes(SoteRules.CHOSEN)
    }

    /** A maze as the game rolls them: 8 columns, each within 5 of the last; odd rows run sideways between them. */
    private fun roll(): Array<BooleanArray> {
        val seed = IntArray(TURNS)
        seed[0] = rand(1, W - 1)
        for (i in 1 until TURNS) seed[i] = rand(maxOf(seed[i - 1] - MAX_STEP, 0), minOf(seed[i - 1] + MAX_STEP, W - 1))
        // rows numbered from the bottom (row 0 is the first you step on)
        val m = Array(W) { BooleanArray(H) }
        var s = 0
        var x = seed[0]
        path.clear()
        for (top in H - 1 downTo 0) {
            val row = H - 1 - top
            if (top % 2 == 1) {
                val nx = seed[++s]
                val step = if (nx >= x) 1 else -1
                var i = x
                while (true) {
                    m[i][row] = true
                    path += i to row
                    if (i == nx) break
                    i += step
                }
                x = nx
            } else {
                m[x][row] = true
                path += x to row
            }
        }
        return m
    }

    private fun mazeTick() {
        val m = maze ?: return
        untrigger()
        val since = now - mazeAt
        val c = chosen?.takeIf { it in party() }
        // the maze holds everyone for 5 ticks from its proc, the teleport 2 ticks inside that: no one moves the moment it
        // lands (the owner)
        // the maze's start is south of the arena's bounds, so the runners put on it aren't in party()
        if (since == MAZE_HOLD) for (q in listOf(owner) + helpers) q.frozen = false
        if (since == TELEPORT) {
            for (q in above()) if (q !== c) jump(q, at(RETURN))
            if (c != null) {
                under = true
                c.clearQueue("queue.hit")
                jump(c, at(UNDER_START))
                c.soundSynth(REALM_SOUND)
                // the path, lit for the chosen one
                for (x in 0 until W) for (y in 0 until H) if (m[x][y]) lit += loc(LIT, CoordGrid(UNDER_X + x, UNDER_Y + y, 3), shape = LocShape.GroundDecor)
            }
            return
        }
        // before the teleport everyone is still held where the maze caught them, which may be past the top
        if (since < TELEPORT) return
        val everyone = mazeParty()
        val below = everyone.filter { it.coords.level == 3 }
        under = below.isNotEmpty()
        for (q in below) if (since > TELEPORT && (since - TELEPORT) % REALM_EVERY == 0) hurt(q, rand(1, 3))
        // the glow above follows the chosen one's tile below
        below.firstOrNull()?.let { glowAt(real(it.coords).x - UNDER_X, real(it.coords).z - UNDER_Y) } ?: glowAt(-1, -1)
        var anyOnMaze = false
        var pastRow = false
        for (q in everyone) {
            val here = real(q.coords)
            if (here.level != 0) continue
            val x = here.x - OVER_X
            val y = here.z - OVER_Y
            val onMaze = x in 0 until W && y in 0 until H
            if (onMaze) anyOnMaze = true
            if (onMaze && y >= TORNADO_ROW) pastRow = true
            // every tick on a wrong tile: the sim's maze hit for your hitpoints, never more than you have (so it can be tick-eaten)
            if (onMaze && !m[x][y]) {
                trigger(x, y)
                hurt(q, minOf(org.rsmod.content.raids.tob.bloat.sote.SoteEngine.mazeDmg(q.hitpoints), q.hitpoints.coerceAtLeast(1)))
            }
            if (crossed < 0 && here.z >= OVER_Y + H) {
                crossed = now
                logger.info { "sotetseg maze: ${q.username} off the top at t$t, clock $now, instance tick $instanceTick" }
            }
        }
        tornadoTick(everyone.filter { it.coords.level == 0 }, pastRow)
        // she wakes as a 4-tick cycle ends once every player above is off the far side of the maze at that moment, even
        // with the chosen one still below, and attacks as the next cycle starts (the owner; tob-recorder: her first
        // attack the tick after she wakes, 14 of 14)
        val allOver = everyone.filter { it.coords.level == 0 }.all { real(it.coords).z >= OVER_Y + H }
        if (crossed >= 0 && !anyOnMaze && allOver && now - crossed >= WAKE && instanceTick == WAKE_TICK) endMaze(quiet = false)
    }

    /**
     * The red tornado: while someone running the maze above is past its third row it comes down the path from the start
     * at walking pace, starting over when it reaches the top, and hurts anyone in the 3x3 round it each tick; with
     * nobody past the third row it goes.
     */
    private fun tornadoTick(runners: List<Player>, past: Boolean) {
        if (!past) {
            tornado?.let { despawn(it) }
            tornado = null
            return
        }
        if (path.isEmpty()) return
        val tor = tornado
        if (tor == null || !tor.isSlotAssigned) {
            tor?.let { despawn(it) }
            tornadoStep = 0
            tornadoAt = path[0]
            val (sx, sy) = tornadoAt
            tornado = spawn(TORNADO, CoordGrid(OVER_X + sx, OVER_Y + sy, 0), walk = true)
        } else if (tornadoStep < path.size - 1) {
            tornadoStep++
            tornadoAt = path[tornadoStep]
            tor.walk(at(OVER_X + tornadoAt.first, OVER_Y + tornadoAt.second))
        } else if (tornadoAt.first != SoteRules.TORNADO_END_COLUMN) {
            tornadoAt = tornadoAt.first + Integer.signum(SoteRules.TORNADO_END_COLUMN - tornadoAt.first) to tornadoAt.second
            tor.walk(at(OVER_X + tornadoAt.first, OVER_Y + tornadoAt.second))
        }
        val (tx, ty) = tornadoAt
        for (p in runners) {
            val here = real(p.coords)
            if (kotlin.math.abs(here.x - (OVER_X + tx)) <= 1 && kotlin.math.abs(here.z - (OVER_Y + ty)) <= 1) hurt(p, rand(TORNADO_MIN, TORNADO_MAX))
        }
    }

    override suspend fun opLoc(name: String, at: CoordGrid, op: Int, access: ProtectedAccess): Boolean {
        if (name != "loc.tob_sotetseg_darkrealm_exit") return false
        // the way out stays open after she wakes: the maze above can finish with the chosen one still below
        jump(access.player, realmExit())
        under = false
        return true
    }

    /**
     * Out of the realm: beside her while anyone else is up in the fight (a runner still dying on the maze counts), else
     * (alone) on the maze's start to run it.
     */
    private fun realmExit(): CoordGrid =
        at(if (mazeParty().any { it.coords.level == 0 } || (listOf(owner) + helpers).any { down(it) }) BESIDE else RETURN)

    /** A wrong tile up top you're on, for this tick: the triggered tile, its blast and its sound (as the game's). */
    private fun trigger(x: Int, y: Int) {
        val tile = CoordGrid(OVER_X + x, OVER_Y + y, 0)
        floor.remove(x to y)?.let { delLoc(it) }
        floor[x to y] = loc(SoteRules.TRIGGERED_TILE, tile, shape = LocShape.GroundDecor)
        triggered = x to y
        gfx(SoteRules.TRIGGERED_GFX, tile)
        sound(SoteRules.TRIGGERED_SOUND, tile, SoteRules.TRIGGERED_SOUND_RADIUS)
    }

    private fun untrigger() {
        val xy = triggered ?: return
        triggered = null
        floor.remove(xy)?.let { delLoc(it) }
        floor[xy] = loc(DARK, CoordGrid(OVER_X + xy.first, OVER_Y + xy.second, 0), shape = LocShape.GroundDecor)
    }

    /** The glow above on the tile the chosen player stands on below (off the maze: none). */
    private fun glowAt(x: Int, y: Int) {
        val tile = if (x in 0 until W && y in 0 until H) x to y else null
        if (glow?.first == tile) return
        glow?.let { (at, l) ->
            delLoc(l)
            floor[at] = loc(DARK, CoordGrid(OVER_X + at.first, OVER_Y + at.second, 0), shape = LocShape.GroundDecor)
        }
        glow = null
        if (tile == null) return
        floor.remove(tile)?.let { delLoc(it) }
        glow = tile to loc(LIT, CoordGrid(OVER_X + tile.first, OVER_Y + tile.second, 0), shape = LocShape.GroundDecor)
    }

    private fun paintFloor(type: String) {
        for (x in 0 until W) for (y in 0 until H) {
            floor.remove(x to y)?.let { delLoc(it) }
            floor[x to y] = loc(type, CoordGrid(OVER_X + x, OVER_Y + y, 0), shape = LocShape.GroundDecor)
        }
    }

    private fun endMaze(quiet: Boolean) {
        logger.info { "sotetseg maze: done at t$t, clock $now, instance tick $instanceTick" }
        tornado?.let { despawn(it) }
        tornado = null
        for (l in lit) delLoc(l)
        lit.clear()
        glow?.let { delLoc(it.second) }
        glow = null
        triggered = null
        if (maze != null) paintFloor(PLAIN)
        maze = null
        if (quiet) return
        epoch++
        transmog(sote, COMBAT)
        sote.defenceLvl = sote.baseDefenceLvl
        nextAttack = t + AFTER_MAZE_FIRST
    }

    override fun progress(): TobHud.Bar? {
        val bar = super.progress() ?: return null
        return if (maze != null) bar.copy(type = TobHud.IMMUNE) else bar
    }

    override fun autoTarget(): Npc? = if (maze == null) sote else null

    override val autoStart: CoordGrid
        get() = CoordGrid(3279, 4325, 0)

    override fun autoAct(p: Player) {
        val m = maze ?: return
        val here = real(p.coords)
        if (here.level == 3 && now - mazeAt > TELEPORT + 6) {
            jump(p, realmExit())
            under = false
        } else if (here.level == 0 && now - mazeAt > TELEPORT + 8 && crossed < 0) {
            // run straight up the path's first column
            val col = (0 until W).first { m[it][0] }
            jump(p, at(OVER_X + col, OVER_Y + H, 0))
        }
    }

    override fun onCleanup() {
        blockPlayers(CoordGrid(X, Y, 0), SIZE, false)
        clearShark()
    }

    override fun barBoss(): Npc? = sote

    override fun debug(): String = "sote ${sote.hitpoints} mazes $mazes inMaze ${maze != null} under $under orbs $orbs next $nextAttack"

    private companion object {
        const val X = 3277
        const val Y = 4326
        const val SIZE = 5
        const val HP = 4000
        const val ENTRY_HP = 2800
        const val DEATH_BALL_ENTRY = 15
        const val IDLE = "npc.tob_sotetseg_noncombat"
        const val COMBAT = "npc.tob_sotetseg_combat"
        const val FIRST_ATTACK = 6
        const val ATTACK_EVERY = 5
        const val ATTACK_REACH = 10
        const val AFTER_MAZE_FIRST = 1
        const val ORB_TICKS = 7

        /** Her hits are rolled on her tick, and a room queue started then fires a tick early (the world queue runs after it). */
        const val HIT_LAG = 1
        const val ORB_MAX = 50
        const val MELEE_MAX = 45
        const val PRAYER_OFF = 5
        const val DEATH_BALL_EVERY = 11
        const val MAX_TEAM = 5
        const val DEATH_BALL_TICKS = 16
        const val DEATH_BALL_SOLO = 70

        /** The death ball's share by team size, then by how many take it (the sim's table). */
        val DEATH_BALL_SHARES = mapOf(
            5 to mapOf(5 to 14, 4 to 21, 3 to 38, 2 to 87, 1 to 350),
            4 to mapOf(4 to 17, 3 to 31, 2 to 70, 1 to 280),
            3 to mapOf(3 to 23, 2 to 52, 1 to 210),
            2 to mapOf(2 to 35, 1 to 140),
            1 to mapOf(1 to 70),
        )
        const val SPLIT_DELAY = 15
        const val SPLIT_RANGE_FLIGHT = 201
        const val SPLIT_MAGE_BASE = 21
        const val SPLIT_MAGE_TILE = 30
        const val SPLIT_MAGE_MIN = 3
        const val ORB_SEQ = "seq.tob_sotetseg_attack_ranged"
        const val MELEE_SEQ = "seq.tob_sotetseg_attack_melee"
        const val DEATH_SEQ = "seq.tob_sotetseg_death"
        const val DEATH_SOUND = "synth.tob_sotetseg_death"
        const val ORB_SOUND = "synth.tob_sotetseg_attack_ranged"

        /** The raid recordings: 404 of 438 orbs. */
        const val ORB_SOUND_RADIUS = 10
        const val ORB_SOUND_DELAY = 10
        const val ORB_HIT_SOUND = "synth.tob_sotetseg_fireball_player_hit"
        const val DEATH_BALL_SOUND = "synth.tob_sotetseg_large_attack_ranged"
        const val DEATH_BALL_HIT_SOUND = "synth.tob_sotetseg_large_fireball_player_hit"
        const val REALM_SOUND = "synth.tob_sotetseg_teleport_shadowrealm"

        /** How far her sounds carry: her melee animation's sound reach in the cache (the death, as the others', 15). */
        const val SOUND_RADIUS = 7
        const val DEATH_SOUND_RADIUS = 15
        const val DEATH_TICKS = 5
        const val DEATH_SEQ_TICKS = 3
        const val W = 14
        const val H = 15
        const val TURNS = 8
        const val MAX_STEP = 5
        const val OVER_X = 3273
        val MAZE_PRACTICE_TILES = (0..4).map { CoordGrid(SoteRules.CROSS_X + it, SoteRules.CROSS_START_Y, 0) }
        const val OVER_Y = 4310
        const val UNDER_X = 3354
        const val UNDER_Y = 4311
        val UNDER_START = CoordGrid(3360, 4309, 3)
        val RETURN = CoordGrid(3274, 4307, 0)
        val BESIDE = CoordGrid(3275, 4327, 0)
        const val TELEPORT = 3
        const val MAZE_HOLD = 5
        const val REALM_EVERY = 7
        const val WAKE = 0
        /** The last tick of her 4-tick cycle (instance tick 4, counted 0). */
        const val WAKE_TICK = 0
        const val WAKE_CYCLE = 4
        const val TORNADO = "npc.tob_sotetseg_creeper"
        const val TORNADO_ROW = 3
        const val TORNADO_MIN = 30
        const val TORNADO_MAX = 40
        const val LIT = "loc.tob_sotetseg_lighttile"
        const val PLAIN = "loc.tob_sotetseg_plaintile"
        const val DARK = "loc.tob_sotetseg_darktile"
    }
}
