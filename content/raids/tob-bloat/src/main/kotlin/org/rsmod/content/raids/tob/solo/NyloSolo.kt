package org.rsmod.content.raids.tob.solo

import kotlin.math.abs
import kotlin.math.max
import org.rsmod.api.instances.InstanceSession
import org.rsmod.api.npc.showHealth
import org.rsmod.api.player.PracticeSettings
import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.output.soundSynth
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.content.raids.tob.stunInPlace
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.hit.Hit
import org.rsmod.game.hit.HitType
import org.rsmod.game.loc.LocAngle
import org.rsmod.game.loc.LocInfo
import org.rsmod.map.CoordGrid

/**
 * The Nylocas, solo: the 31 waves (Blert's table - lanes, sizes, styles, aggros and flickers, and which pillar each
 * goes for, read off real raids), the room cap (12, 24 from wave 20) and natural stalls on the room's 4-tick cycle, the
 * four pillars, splits, the 52-tick explosions, then Nylocas Vasilias.
 *
 * - Nylocas walk their lane to its end, then to their pillar (attacking it until it falls) - or, if aggressive, turn
 *   into the "fighting" form there and come for you (melee ones to a tile straight beside you, ranged and magic ones to
 *   within 2). Only their own style hurts them; a wrong-style hit nulls one for whoever threw it, and after that nothing
 *   that player does hurts it - every hit of theirs shows its shield and a blue 0 (Blert's mechanics guide).
 * - A flicker changes style halfway down its lane (5 ticks in), again 2 ticks later, and many once more at 26 ticks old.
 * - A big one splits into two small ones of random styles when it dies, killed or gone off. Every nylocas explodes
 *   52 ticks after it spawns (a big one 53), hurting anyone next to it (a big one: the 4x4 reaching 2 tiles west and south of its south-west tile).
 * - A pillar that falls hurts you for 25 to 35, and the nylocas that were on it come for you. When all four are down
 *   the room wipes, as in the game (the owner, 12/9): everyone in it goes back outside with the setup they went in with.
 * - Vasilias drops in 16 ticks after the last nylocas goes (a 2-tick descent), melee first, and goes for one of the party
 *   straight away; every 10 ticks he changes to another style.
 *   The wrong style heals him and comes back at you. Melee: two attacks, 4 ticks apart; ranged/magic: one.
 */
class NyloSolo(owner: Player, session: InstanceSession, d: SoloDeps, origin: CoordGrid, copyBase: CoordGrid) :
    SoloRoom(TobRoom.NYLOCAS, owner, session, d, origin, copyBase) {
    override val entry = CoordGrid(3296, 4257, 0)
    override val deadSpots = listOf(CoordGrid(3287, 4243, 0), CoordGrid(3287, 4254, 0), CoordGrid(3290, 4257, 0), CoordGrid(3301, 4257, 0), CoordGrid(3304, 4243, 0), CoordGrid(3304, 4254, 0))
    override val chest = CoordGrid(3297, 4259, 0) to LocAngle.West

    override fun inArena(c: CoordGrid): Boolean = c.z in 4228..4254 && c.x in 3276..3315

    init {
        LIVE += this
    }

    override fun onCleanup() {
        LIVE -= this
    }

    /** A pillar, or a nylocas of this room still in its lane: a Dinh's Shield Bash can't take either (the owner). */
    private fun laneBound(npc: Npc): Boolean =
        pillars.any { it.npc === npc } || nylos.any { n -> n.npc === npc && n.lane?.let { inLane(it, real(npc.coords)) } == true }

    private class Spawn(val lane: String, val x: Int, val y: Int, val big: Boolean, val rot: String, val target: String)

    private class Wave(val stall: Int, vararg val spawns: Spawn)

    private inner class Pillar(val name: String, val x: Int, val y: Int) {
        var hp = 0
        var shaking = false
        var npc: Npc? = null
        var loc: LocInfo? = null
        val up: Boolean
            get() = hp > 0
        val cx: Int
            get() = x + 1
        val cy: Int
            get() = y + 1
    }

    private inner class Nylo(val npc: Npc, val born: Int, val big: Boolean, val lane: String?, rot: String, var aggro: Boolean, var pillar: Pillar?, val wave: Int, val key: String, val spawnTile: CoordGrid? = null) {
        val rot = rot
        var style = rot[0]

        /** This wave's name for it in Blert's sequences (null for a split). */
        var seqName: String? = null
        var fighting = false

        /** The player an aggressive one goes for: picked at random, kept while they're in the room (the owner). */
        var target: Player? = null
        var nextAttack = 0
        var diedAt = -1

        /** Overkilled: it died with another hit of the party's still on its way (a scythe's later splats, a second
         * attacker's), so a big one splits a tick sooner. */
        var overkilled = false
        var exploding = -1
        val nulledBy = HashSet<Player>()

        /** Damage on its way (queued at, amount): a hit that never lands (its queue cleared) drops out after a while. */
        val inbound = ArrayList<IntArray>()

        fun pending(now: Int): Int {
            inbound.removeIf { now - it[0] > PENDING_TICKS }
            return inbound.sumOf { it[1] }
        }
        var biting = false

        /** The last freeze end seen on it, and the tick a freeze on it lets it bite again ([NYLO_BITE_PAUSE]). */
        var freezeSeen = 0
        var biteFrom = 0

        /** Where it stood when its last tick began, the tick that was, and where it stood the tick before. */
        var tickStart: CoordGrid? = null
        var tickStartAt = -1
        var prevTile: CoordGrid? = null

        /** The lane a split came up in: it walks out of it first, as the lane's own nylocas do. */
        var splitLane: String? = null

        /** The last tick hits landed on it, whether one landed after the hit that killed it, and the hits still on their way. */
        var hitTick = -1
        var hitAfterKill = false
        var queuedHits = 0
        var hidden = false
        var labelAt = Int.MIN_VALUE
        val size: Int
            get() = if (big) 2 else 1
    }

    /**
     * Pillars have 50 more hitpoints for each player short of five: 130 (the cache's) with five up to a solo's 330
     * (Jagex's notes give both ends). The tob-recorder raids' health bars put duo at 282 and trio at 232 from how much
     * of the bar a nylo beside a pillar takes a tick against the solo's. Entry mode keeps half again per player fewer.
     */
    private val pillarHp: Int
        get() = if (entryMode) ENTRY_PILLAR_HP * (PILLAR_SCALE_BASE + (MAX_PARTY - (1 + helpers.size).coerceIn(1, MAX_PARTY))) / PILLAR_SCALE_BASE
            else PILLAR_HP + PILLAR_HP_PER_MISSING * (MAX_PARTY - (1 + helpers.size).coerceIn(1, MAX_PARTY))

    private val pillars = listOf(Pillar("SW", OX + 25, OY + 18), Pillar("NW", OX + 25, OY + 29), Pillar("SE", OX + 36, OY + 18), Pillar("NE", OX + 36, OY + 29))
    private val nylos = ArrayList<Nylo>()
    private var wave = 0
    private var nextWaveAt = FIRST_WAVE
    private var lastWaveAt = 0
    private var cycleAt = 0

    /** Wave checks the cap held back, so far. */
    var stalls = 0

    /** Nylocas a wrong-style hit has nulled, so far. */
    var nulls = 0
        private set
    private var bossAt = -1

    /** The tomato's Boss spawn: Vasilias comes [PRACTICE_BOSS_CYCLES_SAVED] cycles sooner than after a real cleanup. */
    private var quickBoss = false

    /** The tick wave 1 spawned (-1 before): the dev replay mode lines Blert's room up with it. */
    var wave1At = -1
        private set

    /** The dev replay mode: the room's tick less the recorded room's, lined up when wave 1 spawns. */
    private var replayOffset = 0

    /** The live nylocas with this key (the replay mode's way to the Blert room's targets). */
    fun byKey(key: String): Npc? = nylos.firstOrNull { it.key == key && it.npc.isSlotAssigned && it.npc.hitpoints > 0 }?.npc
    private var boss: Npc? = null

    /** Who Vasilias goes for: one of the party, picked the moment his drop-in finishes (he never wanders). */
    private var bossTarget: Player? = null
    private var bossStyle = 'M'
    private var formAt = 0
    private var bossNext = 0
    private var bossStepped = Int.MIN_VALUE
    private var bossDead = -1

    /** The last tick Vasilias stepped on. */
    private var bossMoved = -100
    private var allDown = false
    private var lastGoneAt = -1
    private val bossForms = IntArray(STYLES.length)
    private val splitStyles = IntArray(STYLES.length)

    override fun build() {
        nylos.clear()
        splitsDue.clear()
        dying.clear()
        goneAt.clear()
        wave = 0
        nextWaveAt = FIRST_WAVE
        stalls = 0
        nulls = 0
        lastWaveAt = 0
        bossAt = -1
        quickBoss = false
        boss = null
        bossTarget = null
        bossDead = -1
        bossMoved = -100
        allDown = false
        lastGoneAt = -1
        bossForms.fill(0)
        splitStyles.fill(0)
        val standing = findLocs(PILLAR_PRISTINE)
        for (p in pillars) {
            p.hp = pillarHp
            p.shaking = false
            p.npc = unseenUntilStart(spawn(PILLAR_NPC, CoordGrid(p.x, p.y, 0), pillarHp))
            p.loc = standing.firstOrNull { (c, _) -> c.x == p.x && c.z == p.y }?.second
            if (p.loc == null) logger.warn { "nylocas: no support loc at ${p.x}, ${p.y}" }
        }
    }

    override fun onStart() {
        if (NyloReplayHooks.active != null) ownRandom = java.util.Random(REPLAY_SEED)
        scalePillars()
        team = teamSize()
    }

    private var team = 1

    /** The rotten tomato's Boss Spawn: the party round the middle of the room, the last wave just cleared, Vasilias on his way. */
    fun practiceBossSpawn(access: ProtectedAccess) {
        practiceStart(access, BOSS_PRACTICE_TILES) {
            wave = WAVES.size
            nextWaveAt = Int.MAX_VALUE
            quickBoss = true
        }
    }

    /** The room's pillars at the hitpoints for who's in it (they spawn before a team's last members are in). */
    private fun scalePillars() {
        val replay = NyloReplayHooks.active?.takeIf { it.firstWave > 1 }
        for (p in pillars) {
            p.hp = replay?.pillarStart(p.name)?.let { (pillarHp * it / 100).coerceAtLeast(1) } ?: pillarHp
            p.npc?.let {
                it.baseHitpointsLvl = pillarHp
                it.hitpoints = p.hp
            }
        }
    }

    /**
     * Vasilias dies on the killing hit's tick when he's overkilled ([overkilled]), else on the room's next step, and in
     * either case no sooner than 3 ticks after his last step (tob-recorder, 42 boss rooms, death animation against the
     * killing splat: overkilled and still, with it 20 of 20; stepped 2 ticks before, a tick on 2 of 2; the tick before,
     * 2 on 1 of 1; not overkilled, a tick on 13 of 13, and 3 on after a step on the killing tick 2 of 2).
     */
    override fun late() {
        val b = boss ?: return
        if (bossDead < 0 && t > 0 && b.hitpoints <= 1 && overkilled(b) && t - 1 - bossMoved >= BOSS_DEATH_AFTER_MOVE) bossDie(b, t - 1)
    }

    private fun bossDie(b: Npc, at: Int) {
        bossDead = at
        b.hitpoints = 0
        b.routeDestination.clear()
        b.anim(NyloLooks.bossDeath(if (bossStyle == '-') 'M' else bossStyle))
        mes("Nylocas Vasilias is dead.")
    }

    override fun floor(npc: Npc): Int? =
        when {
            npc === boss && bossDead < 0 -> 1
            pillars.any { it.npc === npc } -> 1
            else -> null
        }

    override fun land(npc: Npc, hit: Hit): Int? {
        if (pillars.any { it.npc === npc }) return 0
        if (npc === boss) {
            if (bossDead >= 0 || bossStyle == '-') return 0
            return hit.damage
        }
        val n = nylos.firstOrNull { it.npc === npc } ?: return null
        if (n.hitTick != t) {
            n.hitTick = t
            n.hitAfterKill = false
        }
        if (npc.hitpoints <= 0) n.hitAfterKill = true
        n.queuedHits = (n.queuedHits - 1).coerceAtLeast(0)
        if (HIT_TRACE && wave >= 28) println("nylohit t$t w${n.wave}${if (n.big) "B" else ""}${n.style} ${hit.type} ${hit.damage} by ${attacker(hit)?.username} nulled ${n.nulledBy.map { it.username }}")
        if (hit.queueTag > 0) n.inbound.firstOrNull { it[1] == hit.queueTag - 1 }?.let { n.inbound.remove(it) }
        if (hit.type == HitType.Typeless) return hit.damage.also { overkill(n, it) }
        val p = attacker(hit) ?: return hit.damage.also { overkill(n, it) }
        val wrong = if (hit.queueTag != 0) hit.queueTag == WRONG_AT_THROW else hit.type != styleType(n.style)
        if (wrong && n.nulledBy.add(p)) nulls++
        if (p !in n.nulledBy) return hit.damage.also { overkill(n, it) }
        npc.spotanim(SHIELDED)
        p.soundSynth(DEFLECT_SOUND)
        return 0
    }

    /**
     * A hit on Vasilias is judged by his colour when it was queued: one thrown at the right colour lands as damage
     * even if he changes before it lands, and one thrown at the wrong colour heals him and comes back.
     */
    override fun queued(npc: Npc, hit: org.rsmod.game.hit.HitBuilder) {
        nylos.firstOrNull { it.npc === npc }?.let { n ->
            n.queuedHits++
            val p = attacker(hit)
            val right = hit.type == HitType.Typeless || hit.type == styleType(n.style)
            val dealt = if (right && p !in n.nulledBy) hit.damage else 0
            if (dealt > 0) n.inbound += intArrayOf(t, dealt)
            doom(n)
            if (HIT_TRACE) println("nyloq ${owner.username} ${n.key} t$t w${n.wave}${if (n.big) "B" else ""}${n.style} ${hit.damage} hp ${npc.hitpoints} pend ${n.pending(t) - dealt} by ${p?.username} wep ${p?.worn?.get(3)?.id} mag ${hit.type}")
            hit.queueTag = if (right) dealt + 1 else WRONG_AT_THROW
            return
        }
        if (npc !== boss || bossDead >= 0) return
        if (bossStyle != '-') hit.queueTag = if (rightStyle(hit.type)) TAG_RIGHT else TAG_WRONG
    }

    private fun rightStyle(type: HitType): Boolean = type == HitType.Typeless || type == styleType(bossStyle)

    /** A wrong-colour attack, or one from a player who has nulled the nylocas, hurts nothing and gives no experience. */
    override fun hidesSplats(npc: Npc): Boolean = nylos.any { it.npc === npc && it.hidden }

    override fun blocksXp(npc: Npc, player: Player, type: HitType): Boolean {
        if (type == HitType.Typeless) return false
        nylos.firstOrNull { it.npc === npc }?.let { n -> return type != styleType(n.style) || player in n.nulledBy }
        return npc === boss && bossStyle != '-' && !rightStyle(type)
    }

    override fun healedByHits(npc: Npc, hit: Hit): Boolean {
        if (npc !== boss || bossDead >= 0 || bossStyle == '-') return false
        if (hit.queueTag == TAG_RIGHT) return false
        if (hit.queueTag != TAG_WRONG && rightStyle(hit.type)) return false
        (attacker(hit) ?: inside())?.let { hurt(it, hit.damage, source = npc) }
        return true
    }

    private fun styleType(s: Char): HitType = when (s) {
        'M' -> HitType.Melee
        'R' -> HitType.Ranged
        else -> HitType.Magic
    }

    private fun prayerFor(s: Char): String = when (s) {
        'M' -> "melee"
        'R' -> "missiles"
        else -> "magic"
    }

    private fun typeOf(big: Boolean, fighting: Boolean, s: Char): String =
        NyloLooks.npc(big, fighting, s)

    override fun step() {
        val p = inside()
        val party = party()
        // a nylocas killed this tick is dying (and counts) at the wave check, as Blert's rooms count it
        NyloReplayHooks.active?.let { replay(it) }
        for (n in nylos.toList()) if (n.npc.isSlotAssigned && n.npc.hitpoints <= 0 && n.diedAt < 0) nylo(n, party)
        waves()
        heading.clear()
        for (n in nylos.toList()) nylo(n, party)
        nylos.removeAll { !it.npc.isSlotAssigned }
        cleanupEnd()
        pillarsTick()
        bossTick(party)
    }

    /* ---- waves */

    /**
     * Vasilias comes on the 5th cycle counting the one the last nylocas stops counting in (Blert: 16-19 ticks later). A
     * killed small one is gone 2 ticks after its hitpoints hit 0, as Blert logs it, not when its death animation ends.
     */
    private fun cleanupEnd() {
        if (wave < WAVES.size || bossAt >= 0 || Int.MAX_VALUE in dying) return
        if (nylos.count { it.npc.isSlotAssigned && it.npc.hitpoints > 0 && t - it.born < (if (it.big) BIG_LIFE + BIG_BOOM_TICKS else SMALL_LIFE) } + goneAt.count { it > t } > 0) return
        recordEvent(122, "\"nyloWave\":{\"wave\":$wave,\"nylosAlive\":0,\"roomCap\":$CAP_LATE}")
        bossAt = t + Math.floorMod(WAVE_TICK - instanceTick, CYCLE) + CYCLE * (BOSS_CYCLES - 1 - if (quickBoss) PRACTICE_BOSS_CYCLES_SAVED else 0)
        lastGoneAt = t
        logger.info { "nylocas: last one gone at t$t, Vasilias at t$bossAt" }
    }

    private fun joinLate(replay: NyloReplayHooks.Replay) {
        wave = replay.firstWave - 1
        scalePillars()
    }

    private fun waves() {
        if (instanceTick == WAVE_TICK) cycleAt = t
        if (wave >= WAVES.size) return
        val replayWave = if (wave > 0) NyloReplayHooks.active?.waveAt(wave + 1) else null
        if ((replayWave == null && t < nextWaveAt) || instanceTick != WAVE_TICK) return
        val cap = capFor(wave + 1)
        val alive = roomCount()
        val forced = replayWave?.let { t - replayOffset >= it }
        if (wave + 1 >= TRACE_CHECKS_FROM && System.getenv("TOB_TRIO_TRACE") != null) println("nylocheck ${owner.username} w${wave + 1} t$t count $alive cap $cap alive " + nylos.filter { it.npc.isSlotAssigned && it.npc.hitpoints > 0 }.joinToString(" ") { "w${it.wave}${if (it.big) "B" else if (it.lane == null) "p" else "s"}${t - it.born}" } + " dying ${dying.count { it > t }}")
        if (forced == false || (forced == null && alive >= cap)) {
            stalls++
            mes("Wave ${wave + 1} - Stall | Total Stalls $stalls")
            if (System.getenv("TOB_TRIO_TRACE") != null) println("nylostall ${owner.username} w${wave + 1} t$t alive " + nylos.filter { it.npc.isSlotAssigned && it.npc.hitpoints > 0 }.joinToString(" ") { "w${it.wave}${if (it.big) "B" else "s"}${if (it.aggro) "a" else ""}" } + " dying ${dying.count { it > t }}")
            recordEvent(121, "\"nyloWave\":{\"wave\":${wave + 1},\"nylosAlive\":$alive,\"roomCap\":$cap}")
            return
        }
        val replay = NyloReplayHooks.active
        if (wave == 0 && replay != null && replay.firstWave in 2..WAVES.size) joinLate(replay)
        val w = WAVES[wave]
        wave++
        if (wave1At < 0) wave1At = t
        if (wave1At == t) replay?.let { replayOffset = t - it.wave1 }
        recordEvent(120, "\"nyloWave\":{\"wave\":$wave,\"nylosAlive\":$alive,\"roomCap\":$cap}")
        for (s in w.spawns) spawnNylo(s)
        logger.info { "nylocas: wave $wave at t$t, clock ${d.mapClock.cycle}, instance tick $instanceTick" }
        lastWaveAt = t
        nextWaveAt = t + w.stall.coerceAtLeast(CYCLE)
        if (wave == WAVES.size) mes("Waves: ${clock(t)} | $stalls stalls")
    }

    /**
     * Nylocas the room counts towards its cap: every one in the room, the dead until they leave it, and a big one's two
     * splits in its place from the tick they come out, that tick's check included (tob-recorder, 83 rooms: 1,370 of
     * 1,383 checks). One whose time runs out on that tick doesn't count.
     */
    private fun roomCount(): Int =
        nylos.sumOf {
            val age = t - it.born
            when {
                !it.npc.isSlotAssigned || it.npc.hitpoints <= 0 -> 0
                !it.big -> if (age < SMALL_LIFE) 1 else 0
                age < BIG_LIFE + BIG_BOOM_TICKS -> 1
                else -> 2
            }
        } + dying.count { it > t } + splitsDue.count { it == t }

    /** The tick each dead nylocas stops counting (Int.MAX_VALUE: a big one waiting to split). */
    private val dying = ArrayList<Int>()

    /** The ticks killed big ones' splits come out: after the room's step on them, so its wave check adds them. */
    private val splitsDue = ArrayList<Int>()

    /**
     * When each killed small one leaves the room: 2 ticks after the hit that killed it, which landed in the tick before
     * the room sees it, 1 when it's overkilled (tob-recorder: Vasilias 16-19 ticks after the last nylocas despawns, 28 of
     * 28 rooms).
     */
    private val goneAt = ArrayList<Int>()

    private fun partyIndex(): Int = (party().size - 1).coerceIn(0, SMALL_HP.size - 1)

    private fun spawnNylo(s: Spawn) {
        val first = s.rot[0]
        val facing = when (s.lane) {
            "W" -> org.rsmod.game.map.Direction.East
            "S" -> org.rsmod.game.map.Direction.North
            else -> org.rsmod.game.map.Direction.West
        }
        val npc = spawn(typeOf(s.big, false, first), CoordGrid(OX + s.x, OY + s.y, 0), if (s.big) hp(BIG_HP[partyIndex()], ENTRY_BIG_HP) else hp(SMALL_HP[partyIndex()], ENTRY_SMALL_HP), facing = facing)
        npc.moveRestrict = dev.openrune.types.MoveRestrict.NoClip
        val pillar = if (s.target == "A") null else pillars.first { it.name == s.target }
        val n = Nylo(npc, t, s.big, s.lane, s.rot, s.target == "A", pillar, wave, "w$wave:${s.x}:${s.y}:${if (s.big) "B" else "s"}", CoordGrid(OX + s.x, OY + s.y, 0))
        n.seqName = seqName(s)
        shield(n)
        nylos += n
    }

    /**
     * A nylocas is overkilled when a hit lands on its emptied bar, or when a hit queued after the killing one is still
     * to come (a later attack's, claws' or the dual macuahuitl's second). One queued before it and still in flight
     * doesn't count: it has to land (the owner). tob-recorder, 72 rooms, small ones gone a tick after the killing splat:
     * a 0 after it that tick 415 of 415, a second hit of the same attack due 52 of 52, an attack made after the killing
     * one still due 65 of 69.
     */
    private fun overkill(n: Nylo, damage: Int) {
        val left = n.npc.hitpoints
        if (left <= 0 || (damage >= left && n.npc.queueList.queuedAfterCurrent(HIT_QUEUE))) n.overkilled = true
    }

    /**
     * Where a big's two splits come out: on the tile it ends up on and the one up and to the right of it, and one that
     * comes up in the west or east lane has already taken its first step down it (tob-recorder, nine rooms 12/5-12/14,
     * 438 splits: 438 of 438 on these tiles; the south lane's take no step).
     */
    private fun split(here: CoordGrid, parent: String, bornAt: Int = t) {
        for (i in 0 until 2) {
            val style = NyloReplayHooks.active?.splitStyle("$parent:$i") ?: "MRG"[rand(3)]
            splitStyles[STYLES.indexOf(style)]++
            val c = CoordGrid(here.x + i, here.z + i, 0).let { c ->
                when (LANES.firstOrNull { inLane(it, c) }) {
                    "W" -> CoordGrid(c.x + 1, c.z, 0)
                    "E" -> CoordGrid(c.x - 1, c.z, 0)
                    else -> c
                }
            }
            val npc = spawn(typeOf(false, false, style), c, hp(SMALL_HP[partyIndex()], ENTRY_SMALL_HP))
            npc.moveRestrict = dev.openrune.types.MoveRestrict.NoClip
            val pillar = NyloReplayHooks.active?.splitPillar("$parent:$i")?.let { name -> pillars.firstOrNull { it.name == name && it.up } } ?: splitPillar(c)
            val n = Nylo(npc, bornAt, false, null, style.toString(), !pillar.up, pillar.takeIf { it.up }, wave, "$parent:$i")
            n.style = style
            n.splitLane = LANES.firstOrNull { inLane(it, c) }
            shield(n)
            nylos += n
        }
    }

    private fun look(n: Nylo) {
        transmog(n.npc, typeOf(n.big, n.fighting, n.style))
        shield(n)
    }

    /** Only its own colour's style hurts it, so the others give no experience either. */
    private fun shield(n: Nylo) {
        n.npc.vars[IMMUNE_MELEE] = if (n.style == 'M') 0 else 1
        n.npc.vars[IMMUNE_RANGED] = if (n.style == 'R') 0 else 1
        n.npc.vars[IMMUNE_MAGIC] = if (n.style == 'G') 0 else 1
    }

    /**
     * Nylo Death Indicators: taken off everyone's screen (nothing to see or click) the moment an attack that kills it is
     * thrown, back if that never lands. The room still has it until the hit does.
     */
    override fun restoreLook(npc: Npc) {
        val n = nylos.firstOrNull { it.npc === npc && it.hidden } ?: return
        n.hidden = false
        npc.infoProtocol.setTransparency(SHOWN)
        npc.showAllOps()
    }

    private fun doom(n: Nylo) {
        if (!n.npc.isSlotAssigned || n.npc.hitpoints <= 0) return
        val doomed = PracticeSettings.nyloDeathIndicators(owner) && n.pending(t) >= n.npc.hitpoints
        if (doomed == n.hidden) return
        n.hidden = doomed
        // made see-through and unclickable rather than taken off the clients: a player facing it keeps facing it, as with
        // the game's (client-side) indicator - taking it away turned anyone facing it to face south (the owner)
        if (doomed) {
            if (n.labelAt != Int.MIN_VALUE) n.npc.say("")
            n.npc.infoProtocol.setTransparency(HIDDEN)
            n.npc.hideAllOps()
            // its health bar goes too, and hits land on it unseen ([hidesSplats])
            n.npc.removeHeadbar(n.npc.visHeadbar(org.rsmod.api.config.refs.params.headbar).id)
        } else {
            n.npc.infoProtocol.setTransparency(SHOWN)
            n.npc.showAllOps()
            label(n)
        }
    }

    /** Nyloer: its wave over it in its colour, `s` and the wave it split out on for a split. */
    private fun label(n: Nylo) {
        if (!PracticeSettings.nyloWaveLabels(owner) || n.hidden) return
        n.npc.say("<col=${LABEL_COLOURS.getValue(n.style)}>${if (n.lane == null) "s" else ""}${n.wave}</col>")
        n.labelAt = t
    }

    /** One of [stops] by Blert's weights, as a real tile (null when there are none: it stops at the first tile beside its pillar). */
    /** Which side of [pillar] [c] is on: N, NE, E, SE, S, SW, W, NW (X for over it). */
    private fun side(c: CoordGrid, pillar: Pillar): String {
        val ns = if (c.z < pillar.cy - 1) "S" else if (c.z > pillar.cy + 1) "N" else ""
        val ew = if (c.x < pillar.cx - 1) "W" else if (c.x > pillar.cx + 1) "E" else ""
        return (ns + ew).ifEmpty { "X" }
    }

    private fun nearestPillar(c: CoordGrid): Pillar? = pillars.filter { it.up }.minByOrNull { abs(it.cx - c.x) + abs(it.cy - c.z) }

    /**
     * Where a split walks: a pillar drawn by how near it is, nearest first (tob-recorder, nine rooms 12/5-12/14, 496
     * splits that reached a pillar: 35% the nearest, 30% the next, 17% and 18% the two furthest; nothing else - its
     * sibling, its big's pillar, its colour, the tick - picks it). Fallen pillars stay in the draw and a split that draws
     * one comes for you (the owner's solos 12/9: 0 of 120 splits went for him with all four up, 16 of 22 with one).
     */
    private fun splitPillar(c: CoordGrid): Pillar {
        val byDistance = pillars.sortedBy { abs(it.cx - c.x) + abs(it.cy - c.z) }
        var roll = rand(SPLIT_PILLAR_WEIGHTS.sum())
        for ((i, w) in SPLIT_PILLAR_WEIGHTS.withIndex()) {
            if (roll < w) return byDistance[i]
            roll -= w
        }
        return byDistance.last()
    }

    /* ---- one nylocas's tick */

    private fun nylo(n: Nylo, party: List<Player>) {
        val npc = n.npc
        if (!npc.isSlotAssigned) return
        val age = t - n.born
        val here = real(npc.coords)
        doom(n)
        // killed: a big one splits as it goes
        if (npc.hitpoints <= 0) {
            if (n.diedAt < 0) {
                n.diedAt = t
                if (n.labelAt != Int.MIN_VALUE) npc.say("")
                if (FATE_TRACE) println("nylofate ${owner.username} t$t w${n.wave} ${if (n.big) "big" else if (n.lane == null) "split" else "small"} killed age $age${n.spawnTile?.let { " @${it.x - OX},${it.z - OY}" } ?: ""} key ${n.key}")
                npc.routeDestination.clear()
                // a replayed big whose splits came out a tick early was overkilled, whether or not the recording saw the hit
                if (n.big) NyloReplayHooks.active?.splitAt(n.key)?.let { if (it + replayOffset - t <= BIG_DEATH - 2) n.overkilled = true }
                deathStep(n, here, party)
                // hidden by the death indicators it dies unseen too, as the plugin stops drawing it
                if (!n.hidden) gfx(NyloLooks.deathGfx(n.style), here)
                if (n.big) {
                    dying += Int.MAX_VALUE
                    val delay = NyloReplayHooks.active?.splitAt(n.key)?.let { (it + replayOffset + 1 - t).coerceAtLeast(1) } ?: if (n.overkilled) BIG_DEATH - 1 else BIG_DEATH
                    // the queue runs after the room's step: its last tick is this one plus delay - 1, and t is a tick on by then
                    val due = t + delay - 1
                    splitsDue += due
                    later(delay) {
                        dying.remove(Int.MAX_VALUE)
                        split(if (npc.isSlotAssigned) real(npc.coords) else here, n.key, due)
                    }
                } else {
                    // overkilled ([overkill]) it leaves a tick sooner
                    val early = if (n.overkilled || n.hitTick >= t - 1 && n.hitAfterKill) 1 else 0
                    dying += t - 1 + SMALL_DEATH - early
                    goneAt += t - 1 + SMALL_DEATH - early
                    if (early > 0) despawn(npc)
                }
                dying.removeAll { it <= t }
                goneAt.removeAll { it <= t }
                splitsDue.removeAll { it < t }
            }
            return
        }
        // its time is up: it explodes
        val life = if (n.big) BIG_LIFE else SMALL_LIFE
        if (age >= life) {
            if (n.exploding < 0) {
                n.exploding = t
                if (FATE_TRACE) println("nylofate ${owner.username} t$t w${n.wave} ${if (n.big) "big" else if (n.lane == null) "split" else "small"} expired age $age${n.spawnTile?.let { " @${it.x - OX},${it.z - OY}" } ?: ""} key ${n.key}")
                npc.routeDestination.clear()
                if (n.big) npc.anim(NyloLooks.detonateSeq(n.style))
                gfx(NyloLooks.detonateGfx(n.style), here)
                sound(DETONATE_SIZZLE_SOUND, here, NYLO_SOUND_RADIUS)
                val (min, max) = if (n.big) BIG_BOOM_MIN to BIG_BOOM else SMALL_BOOM_MIN to SMALL_BOOM
                for (q in party) if (inBoom(real(q.coords), here, n.big)) hurt(q, rand(min, max), source = npc).also { if (FATE_TRACE) println("nyloboom ${q.username} t$t w${n.wave} $it") }
            }
            // its splits come up on the tick it goes, 55 ticks old (tob-recorder: 433 of 451; Blert: 1,271 of 1,287)
            if (t - n.exploding >= (if (n.big) BIG_BOOM_TICKS else DETONATE_TICKS)) {
                despawn(npc)
                if (n.big) split(here, n.key)
            }
            return
        }
        n.prevTile = n.tickStart
        n.tickStart = here
        n.tickStartAt = t
        if (n.labelAt == Int.MIN_VALUE || t - n.labelAt >= LABEL_TICKS) label(n)
        // flickers: halfway down the lane, 2 ticks later, and once more at 26 ticks old (Blert)
        if (n.rot.length >= 3 && n.lane != null) {
            val s = when (age) {
                FLICK_1 -> n.rot[1]
                FLICK_2 -> n.rot[2]
                FLICK_3 -> n.rot.getOrNull(3)
                else -> null
            }
            if (s != null && s != n.style) {
                n.style = s
                // a new colour is a new npc to the client: anyone attacking it stops until they click it again
                for (p in d.players) {
                    val i = p.interaction as? org.rsmod.game.interact.InteractionNpc ?: continue
                    if (i.target === npc) p.clearInteractionRoute()
                }
                look(n)
                label(n)
            }
        }
        // the tick it spawns it stands on its spawn tile: its first step is the tick after (tob-recorder: 5,110 of 5,110
        // lane spawns, 3,445 of 3,452 splits)
        if (age == 0) return
        if (SNAP_BIGS && n.big && NyloReplayHooks.active != null) return
        act(n, here, party)
    }

    /** Its tick's move (and bite or attack): [dying], only the step its path takes, the tick after it's killed. */
    private fun act(n: Nylo, here: CoordGrid, party: List<Player>, dying: Boolean = false) {
        val npc = n.npc
        val age = t - n.born
        holdFreeze(n)
        if (frozen(npc)) {
            // frozen in place for the spell's whole freeze, but a nylocas already beside its pillar bites again
            // [NYLO_BITE_PAUSE] ticks after the freeze lands
            val pillar = n.pillar
            if (t < n.biteFrom || n.aggro || pillar == null || !pillar.up || !beside(here, n.size, pillar)) {
                n.biting = false
                return
            }
            if (!dying) bite(n, pillar, t)
            return
        }
        // down the lane first: a split that comes up in a lane too (tob-recorder, five 4-man rooms 12/14: 166 of 166
        // walked straight on to the lane's end)
        val laneEnd = (n.lane ?: n.splitLane)?.takeIf { inLane(it, here) }?.let { laneEnd(it, here) }
        if (laneEnd != null && age < LANE_TICKS) {
            val next = stepToward(here, laneEnd, n.size)
            npc.walk(at(next))
            heading[n] = next
            return
        }
        if (n.aggro && !n.fighting && !dying) {
            n.fighting = true
            look(n)
            (n.target?.takeIf { it in party } ?: (NyloReplayHooks.active?.chase(n.key)?.takeIf { it in party } ?: party.randomOrNull())?.also { n.target = it })?.let { npc.facePlayer(it) }
            // the tick it turns on a player it stands (tob-recorder, ten rooms 12/5-12/14, leaving the lane: 149 of 181
            // coming for a player stood a tick; 529 of 578 going for a pillar walked straight on)
            return
        }
        if (n.aggro) {
            val p = pickTarget(n, party) ?: return
            val pc = tileOf(p)
            val dist = boxDist(pc.x, pc.z, here.x, here.z, here.x + n.size - 1, here.z + n.size - 1)
            val inPlace = if (n.style == 'M') here in meleeSpots(pc, n.size) else dist in 1..AGGRO_RANGE
            if (!inPlace) {
                val next = if (dist > 0) chaseStep(n, here, pc, party) else meleeSpots(pc, n.size).filter { free(it, n.size) && unclaimed(it, n) }.minByOrNull { chebyshev(here, it) }?.let { stepToward(here, it, n.size) } ?: here
                if (STEP_TRACE) println("nylochase t$t ${n.key} ${here.x - OX},${here.z - OY} -> ${next.x - OX},${next.z - OY} after ${p.username} ${pc.x - OX},${pc.z - OY}")
                if (next != here) {
                    npc.walk(at(next))
                    heading[n] = next
                }
                return
            }
            if (!dying && t >= n.nextAttack) attackPlayer(n, p)
            return
        }
        // its pillar fell: it comes for you instead (Blert)
        if (n.pillar?.up == false) {
            if (!dying) n.aggro = true
            return
        }
        val pillar = n.pillar ?: nearestPillar(here)?.also { n.pillar = it }
        if (pillar == null) {
            if (!dying) n.aggro = true
            return
        }
        if (!beside(here, n.size, pillar)) {
            val next = pillarStep(n, here, pillar)
            if (STEP_TRACE) println("nylostep t$t ${n.key} ${here.x - OX},${here.z - OY} -> ${next.x - OX},${next.z - OY}")
            if (next != here) {
                npc.walk(at(next))
                heading[n] = next
            }
            return
        }
        if (dying) return
        if (FATE_TRACE && !n.biting) println("nylostop ${owner.username} t$t ${n.key} ${pillar.name} ${here.x - OX} ${here.z - OY} ${n.size}")
        bite(n, pillar, t)
    }

    private fun bite(n: Nylo, pillar: Pillar, t: Int) {
        val npc = n.npc
        // the first bite comes 3 ticks after it arrives beside the pillar (or a freeze's pause ends): this tick sees
        // the step it took last tick
        if (!n.biting) n.nextAttack = maxOf(n.nextAttack, t + PILLAR_FIRST_BITE)
        n.biting = true
        if (t >= n.nextAttack) {
            n.nextAttack = t + PILLAR_BITE_SPEED
            npc.faceSquare(at(pillar.x, pillar.y), 3, 3)
            npc.anim(attackSeq(n.style, true))
            pillar.hp -= PILLAR_BITE
            if (STEP_TRACE) println("nylobite t$t ${n.key} ${pillar.name}")
            sound(PILLAR_HIT_SOUND, CoordGrid(pillar.cx, pillar.cy, 0), PILLAR_HIT_SOUND_RADIUS)
        }
    }

    /**
     * A nylocas's (or the boss's) ranged or magic attack as the raid recordings show it: sent from its south-west tile
     * (the boss's from its middle tile), 10 cycles a tile, and the hit lands on the tick the projectile arrives (rounded down).
     */
    private fun shot(spot: String, from: Npc, p: Player, magic: Boolean, fromTile: Boolean = false): Int {
        val delay = if (magic) MAGE_PROJ_DELAY else RANGED_PROJ_DELAY
        if (magic) {
            proj(spot, from, p, delay = delay, speed = PROJ_SPEED, startHeight = 50, endHeight = 64, angle = 24, progress = 24, fromTile = fromTile, fromSw = !fromTile)
        } else {
            proj(spot, from, p, delay = delay, speed = PROJ_SPEED, startHeight = 32, endHeight = 64, angle = 16, progress = 48, fromTile = fromTile, fromSw = !fromTile)
        }
        val src = if (fromTile) from.coords.translate(from.size / 2, from.size / 2) else from.coords
        val dist = max(abs(src.x - p.coords.x), abs(src.z - p.coords.z))
        return max(1, (delay + PROJ_SPEED * dist) / 30)
    }

    private fun attackSeq(s: Char, close: Boolean): String = if (close) NyloLooks.meleeAttack(s) else NyloLooks.attack(s)

    private fun attackPlayer(n: Nylo, p: Player) {
        n.nextAttack = t + NYLO_SPEED
        n.npc.facePlayer(p)
        n.npc.anim(NyloLooks.attack(n.style))
        val max = if (n.big) BIG_MAX else SMALL_MAX
        val roll = if (chance(NYLO_ACCURACY)) rand(0, max) else 0
        val delay =
            when (n.style) {
                'M' -> 1
                'R' -> shot(if (n.big) "spotanim.tob_nylocas_rangedprojectile_sizemid" else "spotanim.tob_nylocas_rangedprojectile_size1", n.npc, p, magic = false)
                else -> shot(if (n.big) BIG_MAGE_PROJ else SMALL_MAGE_PROJ, n.npc, p, magic = true)
            }
        val prayer = prayerFor(n.style)
        later(delay) { if (p in party()) hurt(p, roll, prayer = prayer, source = n.npc).also { if (FATE_TRACE) println("nylobite ${p.username} t$t w${n.wave}${n.style} $it") } }
    }

    /** Still short of its lane's mouth: once out on the floor a nylocas never steps back into the lane (Blert). */
    private fun inLane(lane: String, here: CoordGrid): Boolean =
        when (lane) {
            "W" -> here.x < OX + 26
            "S" -> here.z < OY + 19
            else -> here.x > OX + 37
        }

    private fun laneTile(x: Int, z: Int): Boolean =
        (z in WEST_EAST_LANE_Z && (x < OX + 26 || x > OX + 37)) || (x in SOUTH_LANE_X && z < OY + 19)

    private fun laneEnd(lane: String, here: CoordGrid): CoordGrid =
        when (lane) {
            "W" -> CoordGrid(OX + 26, here.z, 0)
            "S" -> CoordGrid(here.x, OY + 19, 0)
            else -> CoordGrid(OX + 37, here.z, 0)
        }

    /**
     * The game's NPC step: diagonally toward the target, else along whichever axis is free; failing those, the free step
     * that gets it closest (a big one leaving a lane, whose straight step would clip the lane wall, slides off it).
     */
    /**
     * Standing under it: one step a random straight way, often still on top of the player, and none at all when that
     * way is blocked (tob-recorder, two solos 12/16: 51 of 54 stepped, every way about as often whichever tile the
     * player stood on, 41 left them under; the 3 that held stood against a wall).
     */
    private fun stepOff(from: CoordGrid, size: Int): CoordGrid {
        val way = when (rand(4)) {
            0 -> CoordGrid(from.x + 1, from.z, 0)
            1 -> CoordGrid(from.x - 1, from.z, 0)
            2 -> CoordGrid(from.x, from.z + 1, 0)
            else -> CoordGrid(from.x, from.z - 1, 0)
        }
        return if (free(way, size)) way else from
    }

    /** Where each nylo is stepping this tick, so two don't take the same free tile in one tick. */
    private val heading = HashMap<Nylo, CoordGrid>()

    private fun stepToward(from: CoordGrid, to: CoordGrid, size: Int, ok: (CoordGrid) -> Boolean = { free(it, size) }): CoordGrid {
        val dx = sign(to.x - from.x)
        val dy = sign(to.z - from.z)
        val opts = listOf(CoordGrid(from.x + dx, from.z + dy, 0), CoordGrid(from.x + dx, from.z, 0), CoordGrid(from.x, from.z + dy, 0))
        opts.firstOrNull { it != from && ok(it) }?.let { return it }
        val here = chebyshev(from, to)
        return (-1..1).flatMap { x -> (-1..1).map { z -> CoordGrid(from.x + x, from.z + z, 0) } }
            .filter { it != from && ok(it) && chebyshev(it, to) <= here }
            .minByOrNull { chebyshev(it, to) * 2 + abs(it.x - to.x) + abs(it.z - to.z) } ?: from
    }

    /**
     * A nylocas killed mid-walk walks on one more tick, the step its own path takes (not always the one it was on),
     * unless it's overkilled: another hit lands on it after the one that killed it that tick, or an attack (a player's,
     * a thrall's) is still on its way to it (tob-recorder, nine rooms 12/5-12/14, killed while walking: 53 of 53 with a
     * hit after the killing one stopped, bigs with an attack still coming 18 of 18; with neither, 548 of 601 walked on,
     * 122 of 513 turning); one already where it was going (beside its pillar, at its player) stays.
     */
    private fun deathStep(n: Nylo, here: CoordGrid, party: List<Player>) {
        if (n.hitTick >= t - 1 && n.hitAfterKill || n.queuedHits > 0 || n.overkilled) return
        // one chasing a player gets no step after it dies: its last is the one on the tick it's killed (tob-recorder,
        // 21 rooms: 0 of 115 moved twice, where 135 of 444 walking to a pillar did); a big one out of its lane neither,
        // the tick it would turn on a player included (17 rooms 12/9-12/16: 0 of 55, down the lane 48 of 56)
        if (n.aggro && n.fighting) return
        if (n.big && n.aggro && (n.lane ?: n.splitLane)?.let { inLane(it, here) } != true) return
        if (SNAP_BIGS && n.big && NyloReplayHooks.active != null) return
        val from = n.tickStart ?: return
        if (from == here) {
            // one biting gets in the bite that falls due the tick after it dies (tob-recorder, 18 rooms: 195 of 269;
            // none with a hit landing after the killing one, 1 of 53)
            val pillar = n.pillar ?: return
            if (n.biting && pillar.up && beside(here, n.size, pillar) && t >= n.nextAttack) bite(n, pillar, t)
            return
        }
        act(n, here, party, dying = true)
    }

    /** A nylocas of [size] at [c] shares a side with [pillar] (none bite it from a corner). */
    private fun beside(c: CoordGrid, size: Int, pillar: Pillar): Boolean {
        val acrossX = c.x + size - 1 >= pillar.x && c.x <= pillar.x + 2
        val acrossZ = c.z + size - 1 >= pillar.y && c.z <= pillar.y + 2
        return (acrossX && (c.z + size == pillar.y || c.z == pillar.y + 3)) || (acrossZ && (c.x + size == pillar.x || c.x == pillar.x + 3))
    }

    /** Where a nylocas of [size] stands to bite [pc]: its south-west tile, with the player straight beside it (no diagonals). */
    private fun meleeSpots(pc: CoordGrid, size: Int): List<CoordGrid> =
        (0 until size).flatMap { i ->
            listOf(
                CoordGrid(pc.x - size, pc.z - i, 0),
                CoordGrid(pc.x + 1, pc.z - i, 0),
                CoordGrid(pc.x - i, pc.z - size, 0),
                CoordGrid(pc.x - i, pc.z + 1, 0),
            )
        }

    /**
     * A blow-up reaches two tiles out from the nylocas's own tiles, every way (tob-recorder: smalls hit 29 of 37 players
     * within two tiles and 2 of 78 three out; bigs 5 of 7 within two).
     */
    private fun inBoom(c: CoordGrid, sw: CoordGrid, big: Boolean): Boolean {
        val far = (if (big) 2 else 1) - 1 + BOOM_REACH
        return c.x - sw.x in -BOOM_REACH..far && c.z - sw.z in -BOOM_REACH..far
    }

    /**
     * A nylocas's step towards its pillar, as the tob-recorder rooms show it (eighteen rooms 12/5-12/14, 7,146 steps
     * walking to a pillar): straight at the pillar's middle (a big one from the middle of its own four tiles), diagonally
     * when it's off both ways; held up, a diagonal goes along z, else along x, but a big one's held by a wall goes along
     * x first (20 rooms: 1,073 of 1,145 big steps, 1,064 z first); a straight step takes the diagonal beside it; with
     * those shut a small one steps to any open tile at random and a big one turns square, else shuffles or waits. Only
     * the lane and room walls clip a diagonal, not a pillar's corner. Out of its lane it never steps back into one.
     * Nylocas block each other only by the tile they stand on (a big one's south-west tile), the room moving them one at
     * a time in the order they came in.
     */
    private fun pillarStep(n: Nylo, here: CoordGrid, pillar: Pillar): CoordGrid {
        val s = n.size
        val dx = if (s == 1) sign(pillar.cx - here.x) else sign(2 * pillar.cx - 2 * here.x - 1)
        val dz = if (s == 1) sign(pillar.cy - here.z) else sign(2 * pillar.cy - 2 * here.z - 1)
        val open = { ox: Int, oz: Int -> (ox != 0 || oz != 0) && canStep(n, here, ox, oz) }
        if (open(dx, dz)) return here.translate(dx, dz)
        val tries =
            if (dx != 0 && dz != 0) (if (s == 2 && !swTaken(here.translate(dx, dz), n)) listOf(dx to 0, 0 to dz) else listOf(0 to dz, dx to 0))
            else if (dx != 0) listOf(dx to 1, dx to -1)
            else listOf(1 to dz, -1 to dz)
        tries.firstOrNull { (ox, oz) -> open(ox, oz) }?.let { (ox, oz) -> return here.translate(ox, oz) }
        if (s == 2) {
            val square = if (dx != 0 && dz != 0) listOf(-dx to dz, dx to -dz) else listOf(-dz to dx, dz to -dx)
            square.filter { (ox, oz) -> open(ox, oz) }
                .minByOrNull { (ox, oz) -> (2 * pillar.cx - 2 * (here.x + ox) - 1).let { it * it } + (2 * pillar.cy - 2 * (here.z + oz) - 1).let { it * it } }
                ?.let { (ox, oz) -> return here.translate(ox, oz) }
            // shut in, a big one shuffles a tile whatever stands there a third of the time (tob-recorder, 20 rooms: 46 of
            // 144 blocked ticks, each to one of the floor tiles round it)
            if (!BIG_SHUFFLE || rand(BLOCKED_BIG_OF) >= BLOCKED_BIG_STEPS) return here
            val shuffle = AROUND.filter { (ox, oz) -> (here.x + ox until here.x + ox + s).all { x -> (here.z + oz until here.z + oz + s).all { z -> (x in here.x until here.x + s && z in here.z until here.z + s) || floorTile(x, z) } } }
            return if (shuffle.isEmpty()) here else shuffle[rand(shuffle.size)].let { (ox, oz) -> here.translate(ox, oz) }
        }
        val any = AROUND.filter { (ox, oz) -> open(ox, oz) }
        return if (any.isEmpty()) here else any[rand(any.size)].let { (ox, oz) -> here.translate(ox, oz) }
    }

    /** An aggressive nylocas's player for this tick: one of the party at random, picked afresh every tick (tob-recorder: three in four ticks a different one of four players). */
    private fun pickTarget(n: Nylo, party: List<Player>): Player? {
        val replay = NyloReplayHooks.active
        val p = (if (replay != null) replay.chaseAt(n.key, t - replayOffset)?.takeIf { it in party } ?: n.target?.takeIf { it in party } else null) ?: party.randomOrNull()
        n.target = p
        return p
    }

    /**
     * An aggressive nylocas's step after [pc], the game's own npc chase (tob-recorder, eighteen rooms, 4,000 steps: 97%):
     * to the tile beside the player its south-west corner heads for, diagonally, else along x, else along z. Any tile of
     * another nylocas (a body too) or a player blocks it, and so does either side of a small one's diagonal.
     */
    private fun chaseStep(n: Nylo, here: CoordGrid, pc: CoordGrid, party: List<Player>): CoordGrid {
        val s = n.size
        val dest = org.rsmod.routefinder.RouteFinding.naiveDestination(here.x, here.z, s, s, pc.x, pc.z, 1, 1)
        val dx = sign(dest.x - here.x)
        val dz = sign(dest.z - here.z)
        if (dx == 0 && dz == 0) return here
        val held = HashSet<Long>()
        for (o in nylos) {
            if (o === n || !o.npc.isSlotAssigned) continue
            val at = (if (o.tickStartAt == t) heading[o] else null) ?: real(o.npc.coords)
            for (x in 0 until o.size) for (z in 0 until o.size) held += key(at.x + x, at.z + z)
        }
        for (q in party) tileOf(q).let { held += key(it.x, it.z) }
        val open = { x: Int, z: Int -> floorTile(x, z) && key(x, z) !in held }
        fun can(ox: Int, oz: Int): Boolean {
            val to = here.translate(ox, oz)
            for (x in to.x until to.x + s) for (z in to.z until to.z + s) {
                if (x in here.x until here.x + s && z in here.z until here.z + s) continue
                if (!open(x, z)) return false
            }
            return s != 1 || ox == 0 || oz == 0 || (open(here.x + ox, here.z) && open(here.x, here.z + oz))
        }
        for ((ox, oz) in listOf(dx to dz, dx to 0, 0 to dz)) if ((ox != 0 || oz != 0) && can(ox, oz)) return here.translate(ox, oz)
        return here
    }

    /** Where [p] stands for the nylocas: the replay's real tile for its player as the tick began, else theirs. */
    private fun tileOf(p: Player): CoordGrid =
        NyloReplayHooks.active?.playerAt(p, t - replayOffset - 1)?.let { (x, z) -> CoordGrid(OX + x, OY + z, 0) } ?: real(p.coords)

    private fun key(x: Int, z: Int): Long = (x.toLong() shl 32) or (z.toLong() and 0xffffffffL)

    /** [n] can step by [ox],[oz]: floor (out of the lanes) and no standing pillar under its new tiles, and no other nylocas on its new south-west tile. */
    private fun canStep(n: Nylo, here: CoordGrid, ox: Int, oz: Int): Boolean {
        val s = n.size
        val to = here.translate(ox, oz)
        for (x in to.x until to.x + s) for (z in to.z until to.z + s) {
            if (x in here.x until here.x + s && z in here.z until here.z + s) continue
            if (!floorTile(x, z)) return false
        }
        if (s == 1 && ox != 0 && oz != 0 && (!cornerOpen(here.x + ox, here.z) || !cornerOpen(here.x, here.z + oz))) return false
        return !swTaken(to, n)
    }

    /** A small one cuts a diagonal past a pillar's corner (tob-recorder, 13 rooms: 29 of 35 did), but not a wall's. */
    private fun cornerOpen(x: Int, z: Int): Boolean = nyloTile(x, z) || pillars.any { p -> x in p.x..p.x + 2 && z in p.y..p.y + 2 }

    private fun floorTile(x: Int, z: Int): Boolean =
        nyloTile(x, z) && !laneTile(x, z) && pillars.none { p -> p.up && x in p.x..p.x + 2 && z in p.y..p.y + 2 }

    /** Another live nylocas walking to a pillar stands on [c]: where it stepped to if it has moved this tick, else where it stands. */
    /**
     * Another live nylocas stands on (or steps onto) [c]. A small one on its last tick before it blows (age 51) no longer
     * holds its tile against another small one: that's when the real ones stack onto a biting nylo (tob-recorder, 20
     * rooms: smalls stepped on 21 of 27 times, onto a small with time left 44 of 1,637; a big one still waits, 1 of 19).
     */
    private fun swTaken(c: CoordGrid, n: Nylo): Boolean =
        nylos.any { o ->
            if (o === n || o.aggro || !o.npc.isSlotAssigned || o.npc.hitpoints <= 0 || o.exploding >= 0) return@any false
            if (!n.big && !o.big && t - o.born >= SMALL_LIFE - 1) return@any false
            ((if (o.tickStartAt == t) heading[o] else null) ?: real(o.npc.coords)) == c
        }

    private fun chebyshev(a: CoordGrid, b: CoordGrid): Int = maxOf(abs(a.x - b.x), abs(a.z - b.z))

    /** Nylocas walk the lanes (no tiles for players) and the floor, and only the pillars stand in their way there. */
    /** No other live nylocas stands on (or is stepping onto) the tiles [n] would take at [c]. */
    private fun unclaimed(c: CoordGrid, n: Nylo): Boolean =
        nylos.none { o ->
            if (o === n || !o.npc.isSlotAssigned || o.npc.hitpoints <= 0 || o.exploding >= 0) return@none false
            val oc = o.npc.routeDestination.lastOrNull()?.let { real(it) } ?: real(o.npc.coords)
            listOf(real(o.npc.coords), oc).any { at -> c.x <= at.x + o.size - 1 && c.x + n.size - 1 >= at.x && c.z <= at.z + o.size - 1 && c.z + n.size - 1 >= at.z }
        }

    private fun free(c: CoordGrid, size: Int): Boolean =
        (0 until size).all { dx -> (0 until size).all { dz -> nyloTile(c.x + dx, c.z + dz) } } &&
            pillars.none { p -> p.up && c.x + size - 1 >= p.x && c.x <= p.x + 2 && c.z + size - 1 >= p.y && c.z <= p.y + 2 }

    /** The tiles a nylocas ever stands on (Blert: 50 trios' positions): the three lanes and the floor between the pillars. */
    private fun nyloTile(x: Int, z: Int): Boolean =
        (z in WEST_EAST_LANE_Z && (x in WEST_LANE_X || x in EAST_LANE_X)) ||
            (x in SOUTH_LANE_X && z in SOUTH_LANE_Z) ||
            (x in FLOOR_WIDE_X && z in FLOOR_WIDE_Z) ||
            (x in FLOOR_NARROW_X && z in FLOOR_NARROW_Z) ||
            (x in FLOOR_NORTH_X && z == FLOOR_NORTH_Z)

    private fun frozen(n: Npc): Boolean = n.vars["varn.freeze_end_clock"] > d.mapClock.cycle

    /** A new freeze on a nylocas keeps the spell's full length; it stops the nylocas biting for [NYLO_BITE_PAUSE]. */
    private fun holdFreeze(n: Nylo) {
        val end = n.npc.vars["varn.freeze_end_clock"]
        if (end == n.freezeSeen) return
        val now = d.mapClock.cycle
        if (end > now) {
            n.biteFrom = now + NYLO_BITE_PAUSE
            n.biting = false
        }
        n.freezeSeen = end
    }

    /* ---- pillars */

    private fun swapPillar(pl: Pillar, type: String) {
        val l = pl.loc ?: return
        pl.loc = d.locRepo.add(l.coords, type, Int.MAX_VALUE, l.angle, l.shape)
    }

    /** The replay mode's tick: the recorded room's hitpoints set on its nylos, and every nylo's tile and pillar's hp traced. */
    private fun replay(r: NyloReplayHooks.Replay) {
        if (wave1At < 0) return
        val b = t - replayOffset
        // the real room's hits landed after its npcs moved: here, as if they had landed at the end of the last tick
        r.hpAt(b - 1)?.forEach { (k, h) ->
            val n = nylos.firstOrNull { it.key == k && it.npc.isSlotAssigned } ?: return@forEach
            if (n.npc.hitpoints > h) {
                n.npc.hitpoints = h
                // a kill no hit made: nothing else takes the body away, so it goes once its death animation is over
                if (h == 0) {
                    n.hitTick = t
                    n.hitAfterKill = r.hitAfterKill(k, b - 1)
                    later(if (n.big) BIG_DEATH else SMALL_DEATH) { if (n.npc.isSlotAssigned) despawn(n.npc) }
                }
            }
        }
        // snapped: bigs stand where the real ones stood at the end of this tick, so splits can be judged on their own
        if (SNAP_BIGS) {
            for (n in nylos) {
                if (!n.big || !n.npc.isSlotAssigned) continue
                val (x, z) = r.bigAt(n.key, b) ?: continue
                n.npc.routeDestination.clear()
                n.npc.telejump(d.collision, at(CoordGrid(OX + x, OY + z, 0)))
            }
        }
        for (k in r.freezes(b - 1)) {
            val n = nylos.firstOrNull { it.key == k && it.npc.isSlotAssigned } ?: continue
            n.npc.vars["varn.freeze_end_clock"] = d.mapClock.cycle + REPLAY_FREEZE
            n.npc.routeDestination.clear()
        }
        println("nylodying b$b " + nylos.filter { it.npc.isSlotAssigned && it.npc.hitpoints <= 0 }.joinToString(" ") { val c = real(it.npc.coords); "${it.key}@${c.x - OX},${c.z - OY}" })
        println("nylotrace b$b " + nylos.filter { it.npc.isSlotAssigned && it.npc.hitpoints > 0 }.joinToString(" ") { val c = real(it.npc.coords); "${it.key}@${c.x - OX},${c.z - OY}" } + " | " + pillars.joinToString(" ") { "${it.name}=${it.hp}" })
    }

    private fun pillarsTick() {
        for (pl in pillars) {
            val npc = pl.npc ?: continue
            if (pl.hp > 0) {
                val hp = pl.hp.coerceIn(1, pillarHp)
                // its health bar over it, no hitsplats (only Verzik's pillars show those)
                if (hp != npc.hitpoints) {
                    npc.hitpoints = hp
                    npc.showHealth()
                }
                if (!pl.shaking && pl.hp * 5 <= pillarHp) {
                    pl.shaking = true
                    swapPillar(pl, PILLAR_COLLAPSING)
                }
                continue
            }
            despawn(npc)
            pl.npc = null
            if (!pl.shaking) swapPillar(pl, PILLAR_COLLAPSING)
            pl.loc?.let { d.worldRepo.locAnim(it, "seq.nylocas_pillar_collapse") }
            sound(PILLAR_COLLAPSE_SOUND, CoordGrid(pl.cx, pl.cy, 0), SOUND_RADIUS)
            later(PILLAR_COLLAPSE_TICKS) { swapPillar(pl, PILLAR_DEAD) }
            // its rubble lands on the party one at a time, the first two together: each is held where they stand that
            // tick and the next, and hurt on the second (tob-recorder 12/14, two 4-man rooms, four falls: 16 of 16)
            for ((i, q) in party().withIndex()) later((i - 1).coerceAtLeast(0)) { rubble(q) }
            mes("A pillar collapses!")
            if (pillars.none { it.up } && !allDown) {
                allDown = true
                wipe()
            }
        }
    }

    private fun rubble(q: Player) {
        if (q !in party()) return
        q.spotanim(PILLAR_RUBBLE_SPOT)
        q.stunInPlace(PILLAR_RUBBLE_HOLD)
        later(1) { if (q in party()) hurt(q, rand(PILLAR_FALL_MIN, PILLAR_FALL_MAX)) }
    }

    /** All four pillars down: the room wipes, as in the game, and starts over with everyone outside it. */
    private fun wipe() {
        val members = (listOf(owner) + helpers).distinct().filter { it.isSlotAssigned && contains(it.coords) }
        for (q in (members + watchers).distinct()) if (q.isSlotAssigned) q.mes(WIPE_LINE)
        blink({
            for (p in members) {
                SoloRespawn.restore(p)
                jump(p, at(entry))
            }
            resets++
            reset()
        })
    }

    override fun hudFor(viewer: Player) {
        if (bossAt >= 0 && t >= bossAt) return NyloCount.close(viewer, d.eventBus)
        NyloCount.show(viewer, roomCount(), cap, d.eventBus)
    }

    /* ---- Nylocas Vasilias */

    /** Mage(n), Range(n), Melee(n) in the chat's style colours. */
    private fun byStyle(counts: IntArray): String =
        "<col=$MAGE_COL>Mage(${counts[STYLES.indexOf('G')]})</col>, <col=$RANGE_COL>Range(${counts[STYLES.indexOf('R')]})</col>, " +
            "Melee(${counts[STYLES.indexOf('M')]})"

    private fun clock(ticks: Int): String = org.rsmod.content.raids.tob.solo.raidTime(ticks)

    private fun seconds(ticks: Int): String = "%d.%d".format(ticks * 6 / 10, ticks * 6 % 10)

    private fun bossTick(party: List<Player>) {
        if (bossAt < 0 || t < bossAt) return
        if (boss == null) {
            // he comes on the instance cycle's spawn tick, whatever the room's own count says
            if (instanceTick != WAVE_TICK) return
            bossAt = t
            logger.info { "nylocas: Vasilias at t$t, clock ${d.mapClock.cycle}, instance tick $instanceTick" }
            recordEvent(123, "\"nyloBoss\":{}")
            mes("Cleanup: ${clock(lastGoneAt)}")
            mes("Boss Spawn: ${clock(bossAt)} | Spawn: ${seconds(bossAt - lastGoneAt)}")
            if (FATE_TRACE) for (o in npcs) if (o.isSlotAssigned && pillars.none { it.npc === o }) println("nyloleft ${owner.username} t$t ${o.visType.id} ${real(o.coords)} hp ${o.hitpoints}")
            val b = spawn(BOSS_SPAWNING, CoordGrid(BOSS_X, BOSS_Y, 0), bossHp(BOSS_HP, ENTRY_BOSS_HP, team))
            b.mode = null
            b.anim(NyloLooks.BOSS_SPAWN)
            boss = b
            bossStyle = '-'
            return
        }
        val b = boss ?: return
        if (bossDead >= 0) {
            if (t - bossDead == BOSS_DEATH_SEQ_TICKS) despawn(b)
            // the room is done at the start of the first cycle after his death animation
            if (!cleared && t - bossDead >= BOSS_DEATH_SEQ_TICKS && instanceTick == WAVE_TICK) {
                cleared = true
                mes("Nylo Boss: ${clock(t - bossAt)} ${byStyle(bossForms)}")
                mes("Big Splits: ${byStyle(splitStyles)}")
                mes("Total Time: ${clock(t)}")
                mes("The way on is open: go back out through the barrier for Sotetseg.")
            }
            return
        }
        if (b.hitpoints <= 1) {
            // a form falling due on the tick he dies still comes (tob-recorder, 12/16 13:36: the new form and the death together)
            if (bossStyle != '-' && t - formAt == formTicks()) form("MRG".filter { it != bossStyle }[rand(2)])
            if (t - bossMoved >= BOSS_DEATH_AFTER_MOVE) bossDie(b, t)
            return
        }
        if (t == bossAt + BOSS_DROP) {
            form('M')
            // his first swing is the tick after his drop-in ends, at whoever's nearest (Blert: 38 of 50 trios at spawn +3,
            // the rest at +6, every one at the closest player)
            bossNext = t + SPAWN_MELEE_FIRST
            val bc = real(b.coords)
            bossTarget = party.minByOrNull { q -> real(q.coords).let { boxDist(it.x, it.z, bc.x, bc.z, bc.x + BOSS_SIZE - 1, bc.z + BOSS_SIZE - 1) } }
        } else if (bossStyle != '-' && t - formAt == formTicks()) {
            form("MRG".filter { it != bossStyle }[rand(2)])
            // every form swings first 2 or 3 ticks in, then every 4 (tob-recorder, 15 rooms: 89 at +2, 51 at +3; 146 of
            // 147 gaps 4 ticks, ranged and magic as much as melee)
            bossNext = t + BOSS_FIRST + if (chance(BOSS_FIRST_LATE)) 1 else 0
        }
        if (bossStyle == '-') return
        var here = real(b.coords)
        fun reach(q: Player) = real(q.coords).let { c -> boxDist(c.x, c.z, here.x, here.z, here.x + BOSS_SIZE - 1, here.z + BOSS_SIZE - 1) }
        // his melee reaches a side, never a corner (tob-recorder: 103 of 103 swings)
        fun beside(q: Player) = real(q.coords).let { c -> reach(q) == 1 && (c.x in here.x until here.x + BOSS_SIZE || c.z in here.z until here.z + BOSS_SIZE) }
        fun inReach(q: Player) = if (bossStyle == 'M') beside(q) else reach(q) in 1..AGGRO_RANGE
        // each attack goes to one of the players he can reach, picked at random, never one under him while anyone else
        // is in reach; with nobody in reach he goes for the nearest (tob-recorder, 15 rooms: 395 of 399 attacks at a
        // player a tile away, the target the same as the last one 32% of the time)
        if (bossTarget?.let { it !in party || !inReach(it) } != false) {
            bossTarget = party.filter { inReach(it) }.let { if (it.isEmpty()) null else it[rand(it.size)] }
                ?: party.minByOrNull { reach(it).let { r -> if (r == 0) Int.MAX_VALUE else r } }
        }
        val p = bossTarget?.takeIf { it in party } ?: return
        val pc = real(p.coords)
        var dist = reach(p)
        val due = t >= bossNext
        if (!frozen(b)) {
            // under him from a form change he holds two ticks and steps on the third, then holds the tick after; later
            // in the form he steps whenever no swing is due (tob-recorder, two solos 12/16: 105 of 105 held at +1 and +2,
            // 51 of 54 stepped at +3, 41 of 42 still under held at +4, 28 of 28 under on a due swing held); his next swing comes
            // the tick after the step at the earliest (six solos replayed with his steps forced: 138 of 140 swings on the real
            // tick); a red click under him keeps him there
            val sinceForm = t - formAt
            val stepNow = sinceForm == UNDER_STEP || (sinceForm > UNDER_STEP && !due && t - bossStepped > 1)
            if (dist == 0) {
                if (stepNow && !redClicking(p)) {
                    b.walk(at(stepOff(here, BOSS_SIZE)))
                    bossStepped = t
                    bossMoved = t
                    bossNext = maxOf(bossNext, t + AFTER_STEP)
                }
            }
            // none on the tick a form comes in (tob-recorder, 28 rooms: 352 of 353 held on it, the drop-in's chase a tick later); he
            // swings from the tile he steps to, the same tick (12/16 13:18 and 11/13 03:02)
            else if (t > formAt && (bossStyle == 'M' && !beside(p) || bossStyle != 'M' && dist > AGGRO_RANGE)) {
                val to = stepToward(here, pc, BOSS_SIZE)
                b.walk(at(to))
                if (to != here) bossMoved = t
                here = to
                dist = reach(p)
            }
        }
        if (!due) return
        // his ranged and magic reach as far as a big nylocas's (the owner): two tiles
        // none at a player whose death has started
        if (dist == 0 || (bossStyle == 'M' && !beside(p)) || dist > AGGRO_RANGE || p.hitpoints <= 0) {
            // a missed first swing of the drop-in (nobody beside him) comes 3 ticks later, then any tick (tob-recorder:
            // 5 of 5 rooms at +4)
            bossNext = maxOf(bossNext, t + if (bossForms.sum() == 1 && t - formAt == SPAWN_MELEE_FIRST) DROP_RETRY else 1)
            return
        }
        bossNext = if (t - formAt < formTicks() - BOSS_GAP) t + BOSS_GAP else Int.MAX_VALUE
        b.facePlayer(p)
        b.anim(NyloLooks.attack(bossStyle))
        recordAttack(b, when (bossStyle) { 'M' -> 4; 'R' -> 5; else -> 6 })
        // his melee lands the tick he swings (tob-recorder: 137 of 137)
        val delay = if (bossStyle == 'M') 0 else shot(if (bossStyle == 'R') "spotanim.tob_nylocas_rangedprojectile_size2" else BOSS_MAGE_PROJ, b, p, magic = bossStyle != 'R', fromTile = true)
        val roll = rand(0, BOSS_MAX)
        val prayer = prayerFor(bossStyle)
        val melee = bossStyle == 'M'
        val land = { if (p in party()) hurt(p, if (!prays(p, prayer)) roll else if (melee) 0 else roll / 4, source = b) }
        // his ranged and magic land the tick after the projectile's arrival tick (tob-recorder, six solos: every one)
        if (delay == 0) land() else later(delay + 1) { land() }
        bossTarget = null
    }

    /** How long his current form lasts: the melee one he drops in as a tick less than the rest (tob-recorder: 22 of 22 rooms). */
    private fun formTicks(): Int = if (bossForms.sum() == 1) FORM_TICKS - 1 else FORM_TICKS

    private fun form(s: Char) {
        val b = boss ?: return
        bossStyle = s
        bossForms[STYLES.indexOf(s)]++
        formAt = t
        // a new form is a new npc to the client: anyone attacking him stops
        for (p in d.players) {
            val i = p.interaction as? org.rsmod.game.interact.InteractionNpc ?: continue
            if (i.target === b) p.clearInteractionRoute()
        }
        b.mode = null
        // a block animation still playing from the old form breaks the new model (the owner, swapping to ranged)
        b.resetAnim()
        transmog(b, when (s) {
            'M' -> "npc.nylocas_boss_melee"
            'R' -> "npc.nylocas_boss_ranged"
            else -> "npc.nylocas_boss_magic"
        })
    }

    /**
     * A nylocas as a bot sees it ([spawnTile]: the real tile a wave nylocas came in on, null for a split; [key]: `wWAVE:X:Z:B|s`
     * from its spawn, a split its parent's key and `:0` or `:1`, as Blert's timelines name them).
     */
    class Target(val npc: Npc, val style: Char, val big: Boolean, val born: Int, val aggro: Boolean, val wave: Int, val onPillar: Boolean, val nulledBy: Set<Player>, val doomed: Boolean, val spawnTile: CoordGrid?, val key: String, val pending: Int, val lane: String?, val spawnStyle: Char, val seqName: String?, val pillarLeft: Double = 1.0) {
        /** Its name in Blert's sequences at [now]: this wave's by lane, slot, size and spawn colour; older by age; splits by colour. */
        fun seqLabel(now: Int): String =
            when {
                lane == null -> "split$style"
                wave < now -> "old$lane${if (big) "B" else "s"}$spawnStyle(-${now - wave})"
                else -> seqName ?: ""
            }
    }

    /** A wave nylocas's sequence name, as Blert's are made: the slot is n/s (west and east lanes, by row) or w/e (the south lane) when its lane's spawns differ in that. */
    private fun seqName(s: Spawn): String {
        val same = WAVES[wave - 1].spawns.filter { it.lane == s.lane }
        val slot = when {
            s.lane == "S" -> if (same.map { it.x }.distinct().size < 2) "" else if (s.x == same.minOf { it.x }) "w" else "e"
            else -> if (same.map { it.y }.distinct().size < 2) "" else if (s.y == same.maxOf { it.y }) "n" else "s"
        }
        return "w$wave${s.lane}$slot${if (s.big) "B" else "s"}${s.rot[0]}"
    }

    fun targets(): List<Target> =
        nylos.filter { it.npc.isSlotAssigned && it.npc.hitpoints > 0 && it.exploding < 0 && it.nulledBy.size < party().size }
            .map { Target(it.npc, it.style, it.big, it.born, it.aggro, it.wave, it.biting, it.nulledBy, it.pending(t) >= it.npc.hitpoints, it.spawnTile, it.key, it.pending(t), it.lane, it.rot[0], it.seqName, it.pillar?.takeIf { p -> it.biting && p.up }?.let { p -> p.hp.coerceAtLeast(0) / pillarHp.toDouble() } ?: 1.0) }

    /** The tick Vasilias drops in (-1 until the last nylocas is gone), and the waves spawned so far. */
    val bossTick: Int
        get() = bossAt

    val wavesSpawned: Int
        get() = wave

    val pillarsStanding: Int
        get() = pillars.count { it.up }

    val wavesTotal: Int
        get() = WAVES.size

    /** The tick the latest wave came in. */
    val waveSpawnedAt: Int
        get() = lastWaveAt

    /** What counts toward the cap now, and the cap the next wave checks against. */
    val roomAlive: Int
        get() = roomCount()

    val cap: Int
        get() = capFor(wave + 1)

    /**
     * The cap wave [n]'s check counts against: wave 20 still checks the early one at every party size. Recorded: a duo
     * held at it for six checks with 12-15 up and two solos for four and thirteen, and none of 200 Blert rooms came
     * into it with 12 or more; wave 21 comes in with up to 20.
     */
    fun capFor(n: Int): Int = if (n >= CAP_WAVE) CAP_LATE else CAP_EARLY

    /** The next tick a wave tries to spawn (a cycle start no earlier than its natural stall allows). */
    val nextWaveCheck: Int
        get() {
            var at = maxOf(t, nextWaveAt)
            while (Math.floorMod(at - cycleAt, CYCLE) != 0) at++
            return at
        }

    /** The tick wave 31 spawns if no wave from here on is held back by the cap (each waits out its natural stall). */
    val lastWaveEta: Int
        get() {
            if (wave >= WAVES.size) return lastWaveAt
            var at = nextWaveCheck
            for (i in wave until WAVES.size - 1) at += WAVES[i].stall.coerceAtLeast(CYCLE)
            return at
        }

    /** A nylocas still to come: its wave, the tick that wave is due (no stalls from here), lane, size, colour on arrival. */
    class Incoming(val wave: Int, val at: Int, val lane: String, val big: Boolean, val style: Char, val aggro: Boolean)

    /** The next [count] waves' nylocas - what players know is coming and line their prefires up for. */
    fun incoming(count: Int): List<Incoming> {
        val out = ArrayList<Incoming>()
        var at = nextWaveCheck
        for (i in wave until minOf(WAVES.size, wave + count)) {
            for (s in WAVES[i].spawns) out += Incoming(i + 1, at, s.lane, s.big, s.rot[minOf(2, s.rot.length - 1)], s.target == "A")
            at += WAVES[i].stall.coerceAtLeast(CYCLE)
        }
        return out
    }

    /** Ticks until [target] goes off on its own. */
    fun lifeLeft(target: Target): Int = (if (target.big) BIG_LIFE else SMALL_LIFE) - (t - target.born)

    override fun autoTarget(): Npc? {
        boss?.let { if (bossDead < 0) return it }
        val p = owner
        return nylos.filter { it.npc.isSlotAssigned && it.npc.hitpoints > 0 && it.style == 'M' }.minByOrNull { abs(real(it.npc.coords).x - real(p.coords).x) + abs(real(it.npc.coords).z - real(p.coords).z) }?.npc
    }

    override val autoStart: CoordGrid
        get() = CoordGrid(3295, 4248, 0)

    override fun barBoss(): Npc? = boss

    /** The bar shows the pillars until Vasilias drops in, then him. */
    override fun progress(): TobHud.Bar? {
        if (t < 0 || cleared) return null
        if (boss != null) return super.progress()
        return TobHud.bar(TobHud.FIGHT, pillars.sumOf { it.hp.coerceAtLeast(0) }, pillars.size * pillarHp)
    }

    override fun debug(): String = nylos.take(4).joinToString(" ") { "${real(it.npc.coords).x - OX},${real(it.npc.coords).z - OY}${it.style}" } + " wave $wave nylos ${nylos.size} (${nylos.count { it.aggro }} aggro) pillars ${pillars.map { it.hp }} boss ${boss?.hitpoints} $bossStyle"

    private companion object {
        private val LIVE: MutableSet<NyloSolo> = java.util.concurrent.ConcurrentHashMap.newKeySet()

        init {
            org.rsmod.api.combat.manager.ShieldBashRules.add { _, npc -> LIVE.any { it.laneBound(npc) } }
        }

        /** Fully see-through for as long as the client lets one effect run (about 11 minutes), and back to normal. */
        val HIDDEN = org.rsmod.game.entity.util.EntityTransparency(0, 32767, 255, 255)
        val SHOWN = org.rsmod.game.entity.util.EntityTransparency(0, 0, 0, 0)
        const val RANGED_PROJ_DELAY = 39
        const val MAGE_PROJ_DELAY = 25
        const val PROJ_SPEED = 10
        const val SMALL_MAGE_PROJ = "spotanim.inferno_babysplitter_mage"
        const val BIG_MAGE_PROJ = "spotanim.inferno_babysplitter_mage_big"
        const val BOSS_MAGE_PROJ = "spotanim.inferno_babysplitter_mage_biggest"
        const val STYLES = "MRG"
        const val MAGE_COL = "0000ff"
        const val RANGE_COL = "008000"
        const val OX = 3264
        const val OY = 4224
        const val FIRST_WAVE = 3
        const val CYCLE = 4
        const val WAVE_TICK = 1
        const val CAP_WAVE = 21
        const val CAP_EARLY = 12
        const val CAP_LATE = 24

        /** A normal-mode nylocas's hitpoints by party size, one to five (Blert's base hitpoints). */
        val SMALL_HP = intArrayOf(8, 8, 8, 9, 11)
        const val ENTRY_SMALL_HP = 2
        const val ENTRY_BIG_HP = 3
        val BIG_HP = intArrayOf(16, 16, 16, 19, 22)
        const val SMALL_LIFE = 52

        /** The longest a hit takes to land (a barrage from across the room): one queued longer ago never will. */
        const val PENDING_TICKS = 6
        val HIT_TRACE = System.getenv("TOB_HIT_TRACE") != null
        val FATE_TRACE = System.getenv("TOB_TRIO_TRACE") != null

        /** A big starts to blow up at 52 like every nylocas (Blert's guide) and is gone, its splits out, 3 later (Blert: 40 of 40 expired bigs leave at 55; smalls at 52). */
        const val BIG_LIFE = 52
        const val BIG_BOOM_TICKS = 3
        private const val TRACE_CHECKS_FROM = 26
        /** A small one that runs out of time is gone the tick it blows (tob-recorder, 12/9: 98 unhit smalls in two real solos, every one gone at 52, none animating first). */
        const val DETONATE_TICKS = 0
        const val BIG_DEATH = 7

        const val SMALL_DEATH = 2
        /** What a blow-up hits for (tob-recorder: smalls 15-18 in 34 of 36 hits, bigs 18-20 in 10). */
        const val SMALL_BOOM_MIN = 15
        const val SMALL_BOOM = 18
        const val BIG_BOOM_MIN = 18
        const val BIG_BOOM = 20
        const val BOOM_REACH = 2
        const val SMALL_MAX = 17
        const val BIG_MAX = 24
        /** An aggressive nylocas attacks every 3 ticks (tob-recorder, 12/9: 108 of 125 repeat attacks in two solos, 14 of 24 in three 5-man rooms). */
        const val NYLO_SPEED = 3
        const val NYLO_ACCURACY = 0.6
        const val AGGRO_RANGE = 2
        const val SHIELDED = "spotanim.tob_nylocas_shielded"
        const val DEFLECT_SOUND = "synth.spellfail"
        const val DETONATE_SIZZLE_SOUND = "synth.tob_nylocas_deathdetonate_sizzle"
        const val PILLAR_HIT_SOUND = "synth.tob_pillar_hit"
        const val PILLAR_COLLAPSE_SOUND = "synth.tob_pillar_collapse"
        const val NYLO_SOUND_RADIUS = 5
        const val PILLAR_HIT_SOUND_RADIUS = 8
        const val SOUND_RADIUS = 15
        const val FLICK_1 = 5
        const val FLICK_2 = 7
        const val FLICK_3 = 26
        const val LABEL_TICKS = 3
        val LABEL_COLOURS = mapOf('M' to "ffffff", 'R' to "00ff00", 'G' to "00ffff")
        const val LANE_TICKS = 14
        val LANES = listOf("W", "S", "E")
        const val REPLAY_FREEZE = 32
        val STEP_TRACE = System.getenv("TOB_NYLO_STEP_TRACE") != null
        val SNAP_BIGS = System.getenv("TOB_NYLO_SNAP_BIGS") == "1"
        val AROUND = listOf(-1 to -1, -1 to 0, -1 to 1, 0 to -1, 0 to 1, 1 to -1, 1 to 0, 1 to 1)
        val SPLIT_PILLAR_WEIGHTS = listOf(35, 30, 17, 18)
        const val BLOCKED_BIG_STEPS = 46
        const val BLOCKED_BIG_OF = 144
        /** Tests: TOB_NYLO_BIG_SHUFFLE=0 keeps a shut-in big one waiting (replays: its shuffles are random). */
        val BIG_SHUFFLE = System.getenv("TOB_NYLO_BIG_SHUFFLE") != "0"
        const val PILLAR_NPC = "npc.tob_nylocas_support"
        const val PILLAR_PRISTINE = "loc.tob_nylocas_support_pristine"
        const val PILLAR_COLLAPSING = "loc.tob_nylocas_support_collapsing"
        const val PILLAR_DEAD = "loc.tob_nylocas_support_dead"
        const val PILLAR_COLLAPSE_TICKS = 4

        /**
         * A pillar's hitpoints in a party of five, and what each missing player adds. A bite takes one: the raid
         * recordings' bites (bite animations only) over their health bars, 17 rooms 12/5-12/15: 183 per bar in 4s, 234
         * in trios, 285 in duos, 328 solo, and solo pillars fell after 317-329 bites - so 180, 230, 280 and 330.
         */
        const val PILLAR_HP = 130
        const val REPLAY_SEED = 19L
        const val PILLAR_HP_PER_MISSING = 50

        /** A blocked big still gets through this often (Blert: 34% onto a small's SW, 56% onto a big's). */

        /** Nylocas bite a pillar every 3 ticks (tob-recorder: 26,668 of 26,725 gaps between bites). */
        const val PILLAR_BITE_SPEED = 3

        /**
         * A nylocas's first bite comes 3 ticks after it shows beside the pillar (tob-recorder: 3,526 of 3,828 first
         * bites; Nylo's count from all raids, 79% of 4,052), so 2 after this code first sees it there.
         */
        const val PILLAR_FIRST_BITE = 2

        /**
         * An Ice Barrage/Burst holds a nylocas in place for the spell's full freeze (the owner, 12/9; a walking big
         * barraged in his real solo hadn't moved 31 ticks on), but a frozen pillar biter bites again 14 ticks after
         * it lands (his real solo: 14 of 16), then every 3: the pause, then [PILLAR_FIRST_BITE], seen a tick late.
         */
        const val NYLO_BITE_PAUSE = 11
        const val MAX_PARTY = 5
        const val PILLAR_SCALE_BASE = 2
        val WEST_EAST_LANE_Z = 4248..4249
        val WEST_LANE_X = 3281..3289
        val EAST_LANE_X = 3302..3310
        val SOUTH_LANE_X = 3295..3296
        val SOUTH_LANE_Z = 4233..4242
        val FLOOR_WIDE_X = 3290..3301
        val FLOOR_WIDE_Z = 4245..4252
        val FLOOR_NARROW_X = 3292..3299
        val FLOOR_NARROW_Z = 4243..4254
        /** The way in at the floor's north edge, where only a big one's far side reaches (tob-recorder, 20 rooms: 17 bigs). */
        val FLOOR_NORTH_X = 3295..3296
        const val FLOOR_NORTH_Z = 4255
        const val ENTRY_PILLAR_HP = 155

        /**
         * One hitpoint a bite at every size: the tob-recorder's solo pillars (330 hp, 16,371 bites over 618 windows) lose
         * 0.976 a bite with a spread of 0.07 a bite (an even 0-2 roll would spread 0.67). tools/nylo-sim/pillar/perbite.py.
         */
        const val PILLAR_BITE = 1

        const val PILLAR_FALL_MIN = 25
        const val PILLAR_FALL_MAX = 35
        const val PILLAR_RUBBLE_SPOT = "spotanim.castlewars_catapult_splash"
        const val PILLAR_RUBBLE_HOLD = 2
        const val BOSS_SPAWNING = "npc.nylocas_boss_spawning"
        const val BOSS_X = 3294
        const val BOSS_Y = 4247
        const val BOSS_SIZE = 4
        const val PRACTICE_BOSS_CYCLES_SAVED = 2
        val BOSS_PRACTICE_TILES = listOf(CoordGrid(3294, 4243, 0), CoordGrid(3292, 4243, 0), CoordGrid(3297, 4243, 0), CoordGrid(3291, 4245, 0), CoordGrid(3298, 4245, 0))
        const val TAG_RIGHT = 1
        const val TAG_WRONG = 2

        /** A nylocas hit thrown at the wrong colour (the right ones carry what they'll deal, plus one). */
        const val WRONG_AT_THROW = -1
        const val IMMUNE_MELEE = "varn.immune_melee"
        const val IMMUNE_RANGED = "varn.immune_ranged"
        const val IMMUNE_MAGIC = "varn.immune_magic"
        const val BOSS_HP = 2500
        const val ENTRY_BOSS_HP = 1800
        const val BOSS_CYCLES = 5
        const val BOSS_DROP = 2
        const val FORM_TICKS = 10
        const val BOSS_FIRST = 2
        const val BOSS_FIRST_LATE = 0.36
        const val BOSS_GAP = 4
        /** Ticks into a form at which he steps off a player under him (tob-recorder, two solos 12/16: 51 of 54). */
        const val UNDER_STEP = 3
        /** His next swing comes no sooner than this many ticks after a step off a player under him (six solos, steps forced). */
        const val AFTER_STEP = 1
        const val BOSS_DEATH_AFTER_MOVE = 3
        const val SPAWN_MELEE_FIRST = 1
        const val DROP_RETRY = 3
        const val BOSS_MAX = 70
        const val BOSS_DEATH_SEQ_TICKS = 5

        /** Each wave's spawns in the order the game makes them, which is the order they move in (tob-recorder: the same in 13 of 13 rooms). */
        val WAVES =
            listOf(
            W(4, S("W", 17, 24, false, "R", "A"), S("S", 32, 9, false, "G", "NE"), S("E", 46, 25, false, "M", "NW")),
            W(4, S("W", 17, 25, false, "G", "NE"), S("S", 31, 9, false, "M", "A"), S("E", 46, 24, false, "R", "SE")),
            W(4, S("W", 17, 24, false, "M", "NE"), S("S", 32, 9, false, "R", "SE"), S("E", 46, 25, false, "G", "A")),
            W(4, S("W", 17, 25, false, "R", "NW"), S("S", 31, 9, true, "G", "SW"), S("E", 46, 24, false, "M", "NE")),
            W(16, S("W", 17, 24, true, "R", "SW"), S("S", 32, 9, false, "M", "SE"), S("E", 46, 25, false, "G", "NE")),
            W(4, S("W", 17, 25, false, "G", "NE"), S("S", 31, 9, false, "R", "NW"), S("E", 45, 24, true, "M", "SE")),
            W(12, S("S", 31, 9, true, "R", "A"), S("S", 32, 9, false, "G", "NE"), S("E", 46, 25, false, "M", "NW")),
            W(4, S("W", 17, 24, true, "G", "A"), S("S", 31, 9, false, "M", "NW"), S("E", 46, 24, false, "R", "SE")),
            W(12, S("W", 17, 24, false, "M", "NE"), S("W", 17, 24, true, "R", "A"), S("E", 46, 25, false, "G", "NW")),
            W(8, S("W", 17, 25, false, "R", "NW"), S("W", 17, 24, false, "R", "A"), S("S", 31, 9, false, "R", "SW"), S("S", 32, 9, false, "R", "SE"), S("E", 45, 24, true, "R", "NE"), S("E", 46, 25, false, "R", "A")),
            W(8, S("W", 17, 24, true, "G", "A"), S("S", 31, 9, false, "G", "SW"), S("S", 32, 9, false, "G", "SE"), S("E", 46, 24, false, "G", "NE"), S("E", 46, 25, false, "G", "A")),
            W(8, S("W", 17, 25, false, "M", "NW"), S("W", 17, 24, false, "M", "A"), S("S", 31, 9, true, "M", "SW"), S("E", 46, 24, false, "M", "NE"), S("E", 46, 25, false, "M", "A")),
            W(8, S("W", 17, 25, false, "R", "NW"), S("W", 17, 24, false, "G", "A"), S("S", 31, 9, false, "M", "SW"), S("S", 32, 9, false, "R", "SE"), S("E", 45, 24, true, "M", "A")),
            W(8, S("W", 17, 25, false, "G", "NW"), S("W", 17, 24, false, "M", "A"), S("S", 31, 9, false, "R", "SW"), S("S", 32, 9, false, "G", "SE"), S("E", 45, 24, true, "R", "A")),
            W(8, S("W", 17, 25, false, "M", "NW"), S("W", 17, 24, false, "R", "A"), S("S", 31, 9, true, "G", "SW"), S("E", 46, 24, false, "R", "NE"), S("E", 46, 25, false, "G", "A")),
            W(4, S("W", 17, 25, false, "RGRG", "NW"), S("S", 31, 9, false, "MGRG", "SW"), S("E", 46, 24, false, "GMRG", "NE")),
            W(12, S("W", 17, 24, true, "GMGM", "SW"), S("S", 31, 9, true, "GMGM", "SE"), S("E", 45, 24, true, "GMGM", "NE")),
            W(8, S("E", 45, 24, true, "RGRG", "NW"), S("W", 17, 24, true, "RGRG", "A"), S("S", 31, 9, true, "RGRG", "SW")),
            W(12, S("S", 31, 9, true, "GMGM", "SE"), S("W", 17, 24, true, "GMGM", "NE"), S("E", 45, 24, true, "GMG", "A")),
            W(16, S("W", 17, 24, true, "MRMR", "NW"), S("S", 31, 9, true, "GRM", "A"), S("E", 45, 24, true, "MRMR", "NE")),
            W(8, S("W", 17, 24, false, "GMRG", "SW"), S("W", 17, 25, false, "GRGM", "NW"), S("E", 46, 24, false, "RMR", "A"), S("E", 46, 25, false, "RMRM", "NE"), S("S", 31, 9, false, "MRMR", "A"), S("S", 32, 9, false, "MGMR", "SE")),
            W(12, S("E", 45, 24, true, "GRM", "A"), S("W", 17, 24, true, "MRMR", "SW"), S("S", 31, 9, false, "GRMG", "SW"), S("S", 32, 9, false, "RGMG", "SE")),
            W(8, S("E", 45, 24, true, "GRMR", "NE"), S("W", 17, 25, false, "GRMR", "NW"), S("W", 17, 24, false, "RGRM", "SW"), S("S", 31, 9, true, "RGM", "A")),
            W(8, S("S", 31, 9, true, "G", "A"), S("W", 17, 24, true, "RGM", "A"), S("E", 45, 24, true, "M", "A")),
            W(8, S("S", 31, 9, true, "R", "SW"), S("W", 17, 24, true, "M", "A"), S("E", 45, 24, true, "GMGM", "SE")),
            W(4, S("S", 31, 9, true, "MGMR", "SW"), S("W", 17, 24, true, "G", "A"), S("E", 45, 24, true, "G", "NE")),
            W(8, S("S", 31, 9, true, "MGRG", "A"), S("W", 17, 24, true, "G", "NW"), S("E", 45, 24, true, "GMGM", "SE")),
            W(4, S("W", 17, 25, false, "MGMR", "NW"), S("W", 17, 24, false, "RMGM", "A"), S("S", 31, 9, false, "GMRG", "SW"), S("S", 32, 9, false, "MRMG", "SE"), S("E", 46, 24, false, "RGMR", "SE"), S("E", 46, 25, false, "GMGM", "NE")),
            W(4, S("W", 17, 25, false, "MRGR", "A"), S("W", 17, 24, false, "RMRM", "SW"), S("S", 31, 9, true, "M", "SE"), S("E", 46, 24, false, "RMGM", "A"), S("E", 46, 25, false, "GRMG", "NE")),
            W(4, S("W", 17, 24, true, "RMRM", "SW"), S("S", 31, 9, false, "GRMG", "SW"), S("S", 32, 9, false, "MRMG", "SE"), S("E", 46, 24, true, "G", "A")),
            W(0, S("W", 17, 25, false, "MRGR", "NW"), S("W", 17, 24, false, "RMRG", "SW"), S("S", 31, 9, false, "GMRM", "SW"), S("S", 32, 9, false, "MGRM", "SE"), S("E", 46, 24, false, "RMRM", "SE"), S("E", 46, 25, false, "GRGR", "NE")),
            )

        @Suppress("FunctionName")
        private fun W(stall: Int, vararg s: Spawn) = Wave(stall, *s)

        @Suppress("FunctionName")
        private fun S(lane: String, x: Int, y: Int, big: Boolean, rot: String, target: String) = Spawn(lane, x, y, big, rot, target)
    }
}
