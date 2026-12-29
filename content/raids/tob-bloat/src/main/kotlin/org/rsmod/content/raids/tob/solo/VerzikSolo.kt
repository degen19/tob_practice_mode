package org.rsmod.content.raids.tob.solo

import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sign
import org.rsmod.api.instances.InstanceSession
import org.rsmod.api.player.PracticeSettings
import org.rsmod.api.player.dialogue.mesanims
import org.rsmod.api.player.hook.TeleportType
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stat.baseHitpointsLvl
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.player.ui.ifCloseModal
import org.rsmod.api.player.vars.boolVarBit
import org.rsmod.content.raids.tob.GreenBallHits
import org.rsmod.content.raids.tob.commands.TobWhitelist
import org.rsmod.content.raids.tob.commands.verzikEnrageAt
import org.rsmod.content.raids.tob.stunInPlace
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.util.EntityFaceAngle
import org.rsmod.game.entity.util.PathingEntityCommon
import org.rsmod.game.hit.Hit
import org.rsmod.game.hit.HitType
import org.rsmod.game.loc.LocAngle
import org.rsmod.game.loc.LocInfo
import org.rsmod.game.loc.LocShape
import org.rsmod.game.proj.ProjAnim
import org.rsmod.map.CoordGrid

/**
 * Verzik Vitur, solo (P1 1500 hitpoints, P2 and P3 2625 each), every phase and the transitions between them.
 *
 * - P1: on her throne behind a shield - melee hits are capped at 10 a hitsplat, ranged and magic at 3; the Dawnbringer
 *   (it comes to you as the fight starts) has a special that hits for 75-150 through it. Every 14 ticks from tick 20
 *   she throws a blast for up to 137 (Protect from Magic halves it); a pillar between you and her takes it instead, and
 *   collapses when it's taken enough. When her shield breaks she climbs down to the middle - the last pillars fall.
 * - P2: every 4 ticks: an urn bomb at your tile (44, 22 on Protect from Missiles - move off it), and every 5th attack a
 *   lightning bolt (0-48, 11-14 alone; insulated boots take 40% off). Stand next to her or under her and she bounces you back 3 tiles and
 *   stuns you instead. Nylocas come with a purple crab (the Athanatos) that heals her until it's killed - a poisoned
 *   weapon kills it outright and the poison hurts her. At 35% the reds: she stops to summon a Nylocas Matomenos that
 *   walks to her and heals her its hitpoints (hits on her heal her while her shield is up), then seven attacks - mostly a
 *   blood blast that heals her half of what it does - and again.
 * - P3: every 7 ticks a melee attack if you're beside her (never her first), else a ranged or magic one (33, half on the
 *   right prayer).
 *   Every fifth attack is a special, in turn: nylocas, webs (she goes to the middle and shoots webs - one on your tile
 *   holds you until you break it, and it snaps if you don't), yellows (stand on the pool or take up to 80) and the green
 *   ball (three-quarters of your hitpoints level). At 20% she enrages: attacks every 5 ticks, and a tornado chases you -
 *   it takes half your hitpoints and heals her three times that, coming back 16 ticks later.
 */
class VerzikSolo(owner: Player, session: InstanceSession, d: SoloDeps, origin: CoordGrid, copyBase: CoordGrid) :
    SoloRoom(TobRoom.VERZIK, owner, session, d, origin, copyBase) {
    override val entry = CoordGrid(3167, 4304, 0)
    override val deadSpots = listOf(CoordGrid(3157, 4325, 0), CoordGrid(3159, 4325, 0), CoordGrid(3161, 4325, 0), CoordGrid(3175, 4325, 0), CoordGrid(3177, 4325, 0), CoordGrid(3179, 4325, 0))
    override val chest = CoordGrid(3170, 4303, 0) to LocAngle.North

    override fun inArena(c: CoordGrid): Boolean = c.x in ARENA_MIN_X..ARENA_MAX_X && c.z in ARENA_MIN_Y..ARENA_MAX_Y

    private var verzik: Npc? = null
    private var phase = 0
    private var nextAttack = 0
    private var attacks = 0
    private var phaseAt = 0
    private var dead = -1
    private var p2Hp = P2_HP

    private var pillarHp = PILLAR_HP_BY_TEAM[0]

    private inner class Pillar(val x: Int, val y: Int) {
        var hp = pillarHp
        var npc: Npc? = null
        var loc: LocInfo? = null
        val up: Boolean
            get() = npc != null
    }

    private val pillars = PILLARS.map { (x, y) -> Pillar(x, y) }

    /* P2 */
    /** Her urns and lightning so far this phase: every fifth is a lightning bolt (a crab throw or a bounce doesn't count). */
    private var volleys = 0
    private var sincePurple = 0
    private var reds = false

    /** A hit other than poison has taken her to [REDS_PCT]: the reds start at her next cycle. */
    private var redsArmed = false
    private var redsAt = -1
    private val redBorn = HashMap<Npc, Int>()
    private val redHome = HashMap<Npc, CoordGrid>()
    private val redGoal = HashMap<Npc, CoordGrid>()
    private val redHeals = ArrayList<Pair<Int, Npc>>()

    private class Urn(val lands: Int, val tile: CoordGrid, val roll: Int)

    private val urns = ArrayList<Urn>()
    private var p2Killed = false

    /** P2: damage thrown at her that hasn't landed yet (a hit counts against the hitpoints she had when it was thrown). */
    private var summoning = -1
    private var athanatos: Npc? = null
    private var athanatosHealFrom = 0
    private var purplePopAt = -1

    /** The purple that's been poisoned: its burst on her comes once, however many poisoned hits land on it. */
    private var poisonedPurple: Npc? = null

    /** A purple poisoned through her healing shield: alive (and out of reach) until its burst at the shield's end. */
    private var heldPurple: Npc? = null

    /* P3 */
    private var special = 0
    private var specialUntil = -1

    /** The tick her last yellows started (-1 until then). */
    private var yellowAt = -1
    private var webStart = -1
    private var webWalked = false
    private var webSpinAt = -1
    private var webFirst = WEB_FIRST_VOLLEY
    private var outStepFor: Player? = null
    private var enragedAt = -1
    private var enraged = false
    private var tornado: Npc? = null
    private var tornadoAt = -1

    /** Her yellows: a tile for each player, each protecting one player. */
    private var yellows: List<CoordGrid> = emptyList()
    private var target: Player? = null
    private var throneNpc: Npc? = null
    private var yellowSafe: Set<Player> = emptySet()

    private inner class Crawler(val npc: Npc, val style: Char, val born: Int) {
        var lockAt = -1

        /** Who it chases: a random player as it starts to move, picked again at random a tick later, then kept. */
        var target: Player? = null
    }

    private val crawlers = ArrayList<Crawler>()
    private val redCrabs = ArrayList<Npc>()

    /** A web: the NPC you're held by (it has no model of its own) and the web you see on its tile. */
    private inner class Web(val npc: Npc, val born: Int, val look: LocInfo) {
        /** When it first caught someone (-1: no one yet). */
        var heldAt = -1
        val holders = LinkedHashSet<Player>()
        val holding: Boolean get() = heldAt >= 0
    }

    private val webs = ArrayList<Web>()
    private val webBlockers = ArrayList<LocInfo>()

    override fun build() {
        throneTurning = null
        throneBlank = null
        showThrone(false)
        phase = 0
        practiceHold = false
        dead = -1
        attacks = 0
        volleys = 0
        sincePurple = PURPLE_COOLDOWN
        reds = false
        redsArmed = false
        redsAt = -1
        summoning = -1
        special = 0
        specialUntil = -1
        yellowAt = -1
        webStart = -1
        target = null
        throneNpc = null
        webSpinAt = -1
        outStepFor = null
        enragedAt = -1
        enraged = false
        tornado = null
        tornadoAt = -1
        yellows = emptyList()
        athanatos = null
        purplePopAt = -1
        heldPurple = null
        crawlers.clear()
        redCrabs.clear()
        redHeals.clear()
        urns.clear()
        sparks.clear()
        p2Killed = false
        bloodHeals = 0
        redBorn.clear()
        redHome.clear()
        redGoal.clear()
        webs.clear()
        for (p in pillars) {
            p.hp = pillarHp
            p.npc = null
            p.loc = null
        }
        verzik = spawn(INITIAL, CoordGrid(P1_X, P1_Y, 0), bossHp(P1_HP, ENTRY_P1_HP, 1))
        // the pillars stand from the start, before she's woken
        for (p in pillars) {
            p.npc = spawn(PILLAR_NPC, CoordGrid(p.x, p.y, 0), pillarHp)
            p.loc = loc("loc.tob_dungeon_verzik_pillar", CoordGrid(p.x, p.y, 0), shape = LocShape.CentrepieceStraight)
        }
        if ((listOf(owner) + helpers).none { holdsDawnbringer(it) }) dropDawnbringer()
    }

    /**
     * The empty throne shows from her climb-down on (her seated forms are drawn in their own), and stays as its stairs
     * open (the friend's raid recordings: the throne varbit goes to 1 7 ticks after her P1 death, 20 of 20, and only
     * back to 0 when a room is reset, never at a kill).
     */
    private fun showThrone(visible: Boolean) {
        for (p in listOf(owner) + helpers) if (p.isSlotAssigned) p.throneVisible = visible
    }

    /**
     * Her throne turns into the way to the treasure room once she's gone: the whole throne goes and the falling stairs
     * stand in its place (the raid recordings, 14 kills: the 5x4 throne swapped for a blank and the 3x4 stairs a tile
     * east, the door 5 ticks on). The falling stairs loop back to whole once the fall ends (126 cycles; the loc rests on
     * its first frame), so the door replaces them on the tick before.
     */
    private fun openThrone() {
        val throne = findLocs(THRONE).firstOrNull()?.second ?: return logger.warn { "verzik: no throne in the room" }
        val at = real(throne.coords)
        // the throne itself goes: the recordings show it swapped for a blank on its tile, which a room reset takes away
        // again (the map's throne comes back)
        throneBlank = loc(THRONE_BLANK, at, throne.angle, throne.shape)
        throneTurning = loc(THRONE_TRANSFORMING, at.translate(1, 0), throne.angle, throne.shape)
        d.worldRepo.locAnim(throneTurning!!, "seq.verzik_throne_transform")
    }

    /** The falling stairs become the open door [THRONE_TRANSFORM_TICKS] after they start (see [openThrone]). */
    private fun throneDoor() {
        val turning = throneTurning ?: return
        throneTurning = null
        delLoc(turning)
        loc(THRONE_DOOR, real(turning.coords), turning.angle, turning.shape)
    }

    private var throneBlank: org.rsmod.game.loc.LocInfo? = null
    private var throneTurning: org.rsmod.game.loc.LocInfo? = null

    /**
     * She starts when you speak to her on her throne: her chathead, the ready prompt, then her answer on the tick she
     * starts, which closes itself a tick later (the raid recordings, 14 starts; the owner's screenshots).
     */
    suspend fun begin(access: ProtectedAccess) {
        if (t >= 0) return
        val v = verzik ?: return
        // anyone in the party starts her (not a bot, nor someone only watching), once the whole party is here (the owner)
        if (access.player in watchers || d.raids.bots?.isBot(access.player) == true) return
        val missing = SoloBarrier.partyOf?.invoke(access.player).orEmpty().filter { !contains(it.coords) }
        if (missing.isNotEmpty()) return access.mes("Your whole party has to be here first: ${missing.joinToString { it.displayName }}.")
        access.chatNpc(v, mesanims.neutral, ASK_LINE, title = VERZIK_TITLE)
        val choice = access.chatMenu("Is your party ready to fight?", "Yes, let's go.", "No, don't start yet.")
        if (choice != 0 || t >= 0) return access.ifClose()
        for (q in (listOf(owner) + helpers).distinct()) if (q.isSlotAssigned && contains(q.coords)) SoloRespawn.save(q)
        access.chatNpcSpecificNp(VERZIK_TITLE, INITIAL, mesanims.neutral, START_LINE)
        val player = access.player
        start()
        later(1) { player.ifCloseModal("interface.chat_left", d.eventBus) }
    }

    override fun onStart() {
        val v = verzik ?: return
        transmog(v, P1)
        phase = 1
        phaseAt = 0
        nextAttack = P1_FIRST
        // the pillars by the party going in, 450 for a solo down to 250 for a five (the owner)
        team = teamSize()
        v.baseHitpointsLvl = bossHp(P1_HP, ENTRY_P1_HP, team)
        v.hitpoints = v.baseHitpointsLvl
        pillarHp = PILLAR_HP_BY_TEAM[(team - 1).coerceIn(0, PILLAR_HP_BY_TEAM.size - 1)]
        for (p in pillars) if (p.up) {
            p.hp = pillarHp
            p.npc?.let { it.baseHitpointsLvl = pillarHp; it.hitpoints = pillarHp }
        }
    }

    private var team = 1

    override fun owns(npc: Npc): Boolean = super.owns(npc)

    override fun floor(npc: Npc): Int? =
        when {
            npc === verzik && dead < 0 -> 1
            pillars.any { it.npc === npc } -> 1
            else -> null
        }

    override fun land(npc: Npc, hit: Hit): Int? {
        if (npc === verzik && practiceHold && attacker(hit) != null) practiceHold = false
        if (pillars.any { it.npc === npc }) return 0
        if (npc === heldPurple) return 0
        if (npc === athanatos) {
            if (hit.queueTag == POISON_QUEUED || poisoned(hit.righthandType()?.name)) {
                // through her healing shield it dies with its burst, held to the shield's end (the owner)
                if (summoning >= 0 && t - summoning < SUMMON_TICKS) {
                    npc.hitpoints = 1
                    heldPurple = npc
                } else {
                    npc.hitpoints = 0
                }
                if (purplePopAt < 0 && poisonedPurple !== npc) poisonPurple(npc)
                return 0
            }
            return hit.damage
        }
        crawlers.firstOrNull { it.npc === npc }?.let { c ->
            if (hit.type == HitType.Typeless) return hit.damage
            return if (hit.type == styleType(c.style)) hit.damage else 0
        }
        if (npc !== verzik) return null
        if (dead >= 0 || phase == 0 || phase == 12 || phase == 23) return 0
        if (phase == 3 && !enraged && hit.damage > 0 && enrageDue(t - phaseAt, forcedEnrage(), npc.hitpoints - hit.damage, npc.baseHitpointsLvl)) enrage(npc)
        if (phase == 2 && !healedByHits(npc, hit)) armReds(npc.hitpoints - hit.damage)
        if (phase == 1) {
            val dawn = hit.righthandType()?.id == DAWNBRINGER.asRSCM(dev.openrune.rscm.RSCMType.OBJ)
            if (dawn) return max(1, hit.damage)
            return when (hit.type) {
                HitType.Melee -> minOf(hit.damage, P1_MELEE_CAP)
                HitType.Typeless -> hit.damage
                else -> minOf(hit.damage, P1_RANGED_CAP)
            }
        }
        return hit.damage
    }

    /**
     * The reds run on a 44-tick cycle from the summon (her shield animation and the red, the last cycle's R44): her shield
     * R1-R10, when hits on her heal her (pink heal splats); her attacks from 12 ticks after the summon, every 4, seven of
     * them; the red pops and heals her 40 ticks after the summon, 4 after her last attack; the next summon 4 after that.
     * Checked against Blert (hits landing on the summon tick hurt her, R1-R10 heal, R11 hurts; the heal 40 ticks after the
     * red appears) and the live recording (first attack 12 ticks after the summon; the pop and its heal splat on the same
     * tick, 4 after her last attack).
     */
    /**
     * Her yellows: no one can attack her through the powerblast; a tester found her one tick late to come back (2 Dec), so
     * the hold ends a tick sooner than the sim's 14 (the first attack goes on the 14th tick after it starts); hits already on their way still land (the sim's P3 rules). Players act after the
     * room's step, by when [t] has moved on to the next tick, so the first click taken is one made on the tick her
     * protection shows and its swing goes off the tick after (the owner, 29 Dec).
     */
    override fun attackable(npc: Npc): Boolean =
        npc !== heldPurple && !(npc === verzik && (yellowAt >= 0 && t in yellowAt + 2..yellowAt + YELLOW_TICKS + YELLOW_AFTER - YELLOW_FIRST_HIT_LEAD || walkingToWebs()))

    /** Clicking her on her way to the webs or through her yellows: you turn to her and stay put (the main game). */
    override fun holdsApproach(npc: Npc): Boolean = npc === verzik

    /** Held in a web you can't attack (the friend's raid recordings: 16 attack clicks in 4 holds, 1 hit). */
    override fun attackable(npc: Npc, by: Player): Boolean = attackable(npc) && !(by.frozen && webs.any { by in it.holders })

    private fun walkingToWebs(): Boolean = specialUntil >= 0 && webStart >= 0 && webSpinAt < webStart

    override fun healedByHits(npc: Npc, hit: Hit): Boolean = npc === verzik && phase == 2 && shielded()

    private fun shielded(): Boolean = summoning >= 0 && t - 1 - summoning in 1..SHIELD_TICKS

    /**
     * A poisoned hit thrown at the purple: the poison cloud shows on it as the attack goes, it never heals her again,
     * and the poison bursts on her at the start of her next cycle - from the throw, not when the hit lands (the raid
     * recordings: the cloud on the attack tick, her poison splat with the globule the next cycle; the sim's P2).
     */
    override fun queued(npc: Npc, hit: org.rsmod.game.hit.HitBuilder) {
        if (npc !== athanatos || purplePopAt >= 0 || poisonedPurple === npc || hit.damage <= 0 || !poisoned(hit.righthandType()?.name)) return
        hit.queueTag = POISON_QUEUED
        poisonPurple(npc)
    }

    private fun poisonPurple(crab: Npc) {
        poisonedPurple = crab
        crab.spotanim("spotanim.verzik_phase2_poisonaura", height = POISON_AURA_HEIGHT)
        var n = nextAttack
        while (n < t) n += P2_EVERY
        purplePopAt = n
    }

    private fun poisoned(weapon: String?): Boolean {
        val name = weapon?.lowercase() ?: return false
        return name.contains("(p") || name.contains("toxic") || name.contains("serpentine") || name.contains("blowpipe")
    }

    private fun styleType(s: Char): HitType = when (s) {
        'M' -> HitType.Melee
        'R' -> HitType.Ranged
        else -> HitType.Magic
    }

    override fun step() {
        val v = verzik ?: return
        if (dead >= 0) {
            if (phase == 3) {
                websTick()
                if (webBlockers.isNotEmpty() && t - webSpinAt >= WEB_LAST) unblockWebs()
            }
            when (t - dead) {
                DEATH_B_AT -> transmog(v, DEATH_BAT)
                DEATH_TICKS + THRONE_TRANSFORM_TICKS -> throneDoor()
                DEATH_TICKS -> {
                    for (w in webs) {
                        if (w.npc.isSlotAssigned) despawn(w.npc)
                        delLoc(w.look)
                    }
                    webs.clear()
                    despawn(v)
                    openThrone()
                    cleared = true
                    mes("Verzik Vitur is defeated. The Theatre is complete - the supply chest outside takes you to any room.")
                }
            }
            return
        }
        when (phase) {
            1 -> p1(v)
            12 -> p1to2(v)
            2 -> p2(v)
            23 -> p2to3(v)
            3 -> p3(v)
        }
        crawlersTick()
        websTick()
    }

    /* ---- P1 */

    private fun p1End(v: Npc, at: Int) {
        phase = 12
        phaseAt = at
        v.hitpoints = 0
        v.anim("seq.verzik_phase1_death")
        for (p in party()) takeDawnbringer(p)
        clearDawnbringers()
        mes("Verzik Vitur's shield breaks!")
    }

    private fun p1(v: Npc) {
        if (v.hitpoints <= 1) {
            p1End(v, t)
            return
        }
        val p = inside() ?: return
        shareDroppedDawnbringer()
        for (pl in pillars) if (pl.up) pl.npc?.hitpoints = pl.hp.coerceIn(1, pillarHp)
        // her clap starts 2 ticks before she checks who she can see (raid recordings: 18 ticks after her form, the orb 2 later; the 6 rooms at 19 used quick start)
        if (t == nextAttack - P1_WINDUP) v.anim("seq.verzik_phase1_attack_magic")
        if (t < nextAttack) return
        nextAttack = t + P1_EVERY
        recordAttack(v, 12)
        // an orb at every player in the room, each with its own roll (the owner)
        // whether a pillar covers you is settled on her clap, from where you stood then: stepping out after it is safe (the owner)
        val orbRolls = party().map { q -> Triple(q, rand(0, P1_MAX), pillars.firstOrNull { it.up && blocks(it, center(v), real(q.coords)) }) }
        for ((q, roll, cover) in orbRolls) orb(v, q, roll, cover)
        logger.info { "verzik P1 clap t$t " + orbRolls.joinToString(" ") { (q, _, c) -> "${q.username}@${real(q.coords)}${if (c != null) " covered" else " open"}" } }
    }

    /**
     * Her P1 orb, sent from her hands [P1_WINDUP] ticks after her clap starts (the friend's raid recordings, 115 orbs): it
     * leaves 20 cycles after the send and flies 15 cycles a tile; the hit shows on the tick it arrives, rounded down
     * (2 tiles: 1 tick after the send, 3 after the clap - 97 of 98; 7 tiles 4, 9 tiles 5; a queued hit shows a tick after it's queued). A pillar between her and you takes it instead.
     */
    private fun orb(v: Npc, p: Player, roll: Int, cover: Pillar?) {
        if (p !in party()) return
        val from = real(v.coords).translate(P1_FROM_X, P1_FROM_Y)
        val target = real(p.coords)
        val pillar = cover?.takeIf { it.up }
        val tile = pillar?.let { CoordGrid(it.x + 1, it.y + 1, 0) } ?: target
        val end = P1_LAUNCH + P1_PER_TILE * max(abs(tile.x - from.x), abs(tile.z - from.z))
        val hits = end / 30
        d.worldRepo.projAnim(
            ProjAnim(
                spotanim = "spotanim.verzik_phase1_projectile".asRSCM(RSCMType.SPOTANIM),
                startHeight = P1_START_HEIGHT,
                endHeight = if (pillar != null) P1_PILLAR_END_HEIGHT else P1_END_HEIGHT,
                startTime = P1_LAUNCH,
                endTime = end,
                angle = P1_SLOPE,
                progress = 0,
                sourceIndex = 0,
                targetIndex = if (pillar != null) 0 else -(p.slotId + 1),
                startCoord = at(from),
                endCoord = if (pillar != null) at(tile) else p.coords,
            ),
        )
        if (pillar != null) {
            gfx("spotanim.verzik_phase1_impactpillar", tile, height = 60, delay = end)
            sound(PILLAR_HIT_SOUND, tile, SOUND_RADIUS, delay = end)
            // a pillar takes its own roll, whatever the orb would have done to you: 40-60, evenly (the owner)
            val dealt = rand(PILLAR_HIT_MIN, PILLAR_HIT_MAX)
            later(hits + 1) {
                pillar.hp -= dealt
                pillar.npc?.let { showDamage(it, dealt, pillar.hp, pillarHp) }
                if (pillar.hp <= 0) collapse(pillar)
            }
            return
        }
        p.spotanim("spotanim.verzik_phase1_impact", delay = end)
        sound(P1_IMPACT_SOUND, target, SOUND_RADIUS, delay = end)
        // rolled as she sends it and not capped to your hitpoints till it lands: eating that tick doesn't save you
        later(hits + 1) {
            val q = p.takeIf { it in party() } ?: return@later
            hurt(q, if (prays(q, "magic")) roll / 2 else roll, source = v, overhit = true, recoil = false)
        }
    }

    /**
     * Her P2 urn, lightning and blood: they arrive (and hit) 2 ticks after she throws them up to 4 tiles away, then a tick
     * later every 2 tiles further (the raid recordings: 3 / 4 tiles 39 cycles in flight (1,047 of 1,059), 5 tiles 69,
     * 6-7 99, 8 129, 10 159).
     */
    private fun p2Ticks(from: CoordGrid, to: CoordGrid): Int {
        val d = max(abs(from.x - to.x), abs(from.z - to.z))
        return if (d <= P2_NEAR_TILES) P2_NEAR_TICKS else P2_NEAR_TICKS + d / 2 - 1
    }

    private fun center(n: Npc): CoordGrid = real(n.coords).let { CoordGrid(it.x + n.size / 2, it.z + n.size / 2, 0) }

    /** A pillar is between her and you when the line from her to you crosses it. */
    private fun blocks(p: Pillar, from: CoordGrid, to: CoordGrid): Boolean {
        val n = max(abs(to.x - from.x), abs(to.z - from.z)).coerceAtLeast(1)
        for (i in 1 until n) {
            val x = from.x + (to.x - from.x) * i / n
            val y = from.z + (to.z - from.z) * i / n
            if (x in p.x..p.x + 2 && y in p.y..p.y + 2) return true
        }
        return false
    }

    /**
     * A pillar falls (the friend's raid recordings, 14 rooms alike): the pillar goes and a collapsing-pillar NPC on its
     * 5x5 plays the fall and stays as rubble for the rest of the room; the 5x5 is blocked for 6 ticks while it falls.
     */
    private fun collapse(p: Pillar) {
        val npc = p.npc ?: return
        despawn(npc)
        p.npc = null
        p.loc?.let { delLoc(it) }
        p.loc = null
        val wide = CoordGrid(p.x - 1, p.y - 1, 0)
        val rubble = spawn(COLLAPSING_PILLAR, wide, null, walk = false).also { it.anim("seq.verzik_pillar_collapse") }
        later(PILLAR_FADE_TICKS + 1) {
            if (rubble.isSlotAssigned) {
                transmog(rubble, FADING_RUBBLE)
                rubble.anim("seq.verzik_pillar_fade")
            }
        }
        later(PILLAR_RUBBLE_TICKS + 1) { if (rubble.isSlotAssigned) despawn(rubble) }
        val blockers = (0 until PILLAR_FALL_SIZE).flatMap { dx ->
            (0 until PILLAR_FALL_SIZE).map { dz -> loc(PILLAR_BLOCKER, CoordGrid(wide.x + dx, wide.z + dz, 0), shape = LocShape.CentrepieceStraight) }
        }
        later(PILLAR_BLOCKED_TICKS + 1) { for (b in blockers) delLoc(b) }
        for (q in party()) {
            val c = real(q.coords)
            if (boxDist(c.x, c.z, p.x, p.y, p.x + 2, p.y + 2) > 1) continue
            hurt(q, rand(PILLAR_FALL_MIN, PILLAR_FALL_MAX))
            q.spotanim("spotanim.stunned_thieving")
            q.routeDestination.clear()
        }
    }

    private fun p1to2(v: Npc) {
        val since = t - phaseAt
        if (since == T12_AT) {
            // the last pillars fall with her climb-down, not as she dies (the raid recordings: 4 ticks on, 14 of 14)
            for (p in pillars) collapse(p)
            despawn(v)
            verzik = spawn(T12, CoordGrid(P1_X, P1_Y, 0), null).also { it.walk(at(P1_X, T12_END_Y)) }
            throneNpc = spawn(THRONE_NPC, CoordGrid(THRONE_NPC_X, THRONE_NPC_Y, 0), null, walk = false)
        }
        if (since == T12_AT + THRONE_NPC_TICKS) {
            throneNpc?.let { despawn(it) }
            throneNpc = null
            showThrone(true)
        }
        if (since == T12_TICKS) {
            verzik?.let { despawn(it) }
            val nv = spawn(P2, CoordGrid(P2_X, P2_Y, 0), bossHp(P2_HP, ENTRY_P2_HP, team))
            p2Hp = nv.baseHitpointsLvl
            verzik = nv
            phase = 2
            phaseAt = t
            attacks = 0
            volleys = 0
            sincePurple = PURPLE_COOLDOWN
            nextAttack = t + P2_FIRST
        }
    }

    /* ---- P2 */

    private fun p2End(v: Npc, at: Int) {
        p2Killed = false
        redHeals.clear()
        phase = 23
        phaseAt = at
        v.hitpoints = 0
        v.anim("seq.verzik_phase2_death")
        athanatos?.let { despawn(it) }
        athanatos = null
        purplePopAt = -1
        for (r in redCrabs) despawn(r)
        redCrabs.clear()
    }

    private fun p2(v: Npc) {
        if (v.hitpoints <= 1 || p2Killed) {
            p2End(v, t)
            return
        }
        if (practiceHold) return
        athanatosTick(v)
        redsTick(v)
        sparksTick(v)
        if (party().isEmpty()) return
        // only a hit that isn't poison starts them (the purple's burst doesn't), at the start of her next cycle
        if (!reds && redsArmed && t >= nextAttack) {
            reds = true
            summonReds(v)
            return
        }
        if (reds && redsAt >= 0 && t - redsAt >= RED_CYCLE) {
            summonReds(v)
            return
        }
        if (summoning >= 0 && t - summoning < SUMMON_TICKS) return
        if (t < nextAttack) return
        nextAttack = t + P2_EVERY
        val vr = real(v.coords)
        val reach = { q: Player -> real(q.coords).let { boxDist(it.x, it.z, vr.x, vr.z, vr.x + v.size - 1, vr.z + v.size - 1) } }
        // the bounce (the owner, his sim): with the whole team beside her as her attack comes she always bounces one of
        // them, with only some of them half the time, whoever it is picked evenly from those beside her. Beside her as the
        // tick began: stepping in on her attack tick is safe (tob-recorder, 19 rooms: 20 of 20 bounces had someone beside
        // her the tick before, none of 600 attacks with someone beside her only on the tick itself; whole team 1 of 1,
        // part of it 19 of 34)
        val team = party()
        VerzikBounce.bounced(team.filter { reach(it) <= 1 }, team.size, { chance(VerzikBounce.PARTIAL_CHANCE) }) { it.random() }?.let { b ->
            attacks++
            sincePurple++
            bounce(v, b, under = reach(b) == 0)
            return
        }
        val p = team.random()
        val d = reach(p)
        // out on the far east or west of the room she can't reach you: her cycle runs on, the attack is lost
        if (d > P2_RANGE) return
        attacks++
        sincePurple++
        if (reds) {
            // seven attacks a cycle (R12-R36), then nothing until the next summon
            if (t - redsAt > REDS_LAST_ATTACK) return
            // an attack that isn't blood is the next of her volleys, every fifth still the lightning (tob-recorder, 19 rooms:
            // 14 of 14 lightnings among the reds were a fifth volley counted on from before them, no fifth was an urn)
            if (chance(RED_BLOOD_CHANCE)) bloodBlast(v, p) else p2Volley(v, p)
            return
        }
        if (sincePurple > PURPLE_COOLDOWN && athanatos == null && chance(PURPLE_CHANCE)) {
            purple(v, p)
            sincePurple = 0
            return
        }
        p2Volley(v, p)
    }

    private fun p2Volley(v: Npc, p: Player) {
        volleys++
        if (volleys % 5 == 0) zap(v, p) else urn(v, p)
    }

    /** Her ranged: she faces the one she's attacking, and an urn goes out at every player's tile (the owner). */
    private fun urn(v: Npc, p: Player) {
        recordAttack(v, 14)
        v.facePlayer(p)
        v.anim("seq.verzik_phase2_attack_magic")
        sound(P2_CAST_SOUND, center(v), P2_SOUND_RADIUS)
        for (q in party()) {
            val tile = real(q.coords)
            // a real solo, frame by frame: it leaves her half a tick into her cast and bursts on the tile 2 ticks after it
            val ticks = p2Ticks(center(v), tile)
            projTiles("spotanim.verzik_phase2_ranged", center(v), tile, delay = ticks * 30, speed = 0, startHeight = P2_START_HEIGHT, endHeight = 0, angle = 12, start = P2_LAUNCH, progress = P2_START_OFFSET)
            // half to all of her max, never less (the owner)
            urns += Urn(t + ticks, tile, rand(URN_MAX / 2, URN_MAX))
        }
    }

    /**
     * An urn bursts as it lands and hurts only whoever stands on its tile then: judged after the tick's movement (in
     * [late]), so stepping off before it lands dodges it; the burst and the hitsplat show as it lands.
     */
    private fun urnsLand() {
        val landing = urns.filter { it.lands <= t }
        if (landing.isEmpty()) return
        urns.removeAll(landing)
        for (u in landing) {
            gfx("spotanim.verzik_ranged_impact", u.tile, delay = 30)
            for (q in party()) if (real(q.coords) == u.tile) hurt(q, if (prays(q, "missiles")) u.roll / 2 else u.roll, source = verzik, overhit = true, recoil = false)
        }
    }

    private fun zap(v: Npc, p: Player) {
        recordAttack(v, 15)
        v.facePlayer(p)
        v.anim("seq.verzik_phase2_attack_magic")
        sound(P2_CAST_SOUND, center(v), P2_SOUND_RADIUS)
        // Blert's solos: its hit shows 2 ticks after her attack (122 of 236), as the spark arrives
        val ticks = p2Ticks(center(v), real(p.coords))
        val lands = proj("spotanim.verzik_phase2_lightning", v, p, delay = P2_LAUNCH, speed = 0, offset = ticks * 30 - P2_LAUNCH, startHeight = P2_START_HEIGHT, endHeight = 96, angle = 12, progress = P2_START_OFFSET)
        sparks += Spark(t + lands, p, null, 0, back = false)
    }

    private class Spark(val at: Int, val on: Player, val from: Player?, val hops: Int, val back: Boolean)

    private val sparks = ArrayList<Spark>()

    /**
     * Her lightning, as it reaches each player (the owner): it jumps on to another player within [ZAP_BOUNCE_RANGE]
     * tiles, 3-7 to whoever it jumps from, back to the one it just came from only if there's no one else; players stacked
     * on one tile count as one, so it never jumps between them. Back there, or once it has jumped one fewer times than
     * there are players (a duo: A to B, and B takes it), it hits whoever it reaches for full; with nobody to jump to, full on the one it's
     * on. A jump whose line crosses her stops on her and hurts her 15-20 (tob-recorder: 28 of 28 team chains ended in
     * her, each player it touched taking 3-7).
     */
    private fun sparksTick(v: Npc) {
        val due = sparks.filter { it.at <= t }
        if (due.isEmpty()) return
        sparks.removeAll(due)
        val here = party()
        for (s in due) {
            val q = s.on.takeIf { it in here } ?: continue
            q.spotanim(ZAP_SHOCK)
            sound(ZAP_SOUND, real(q.coords), P2_SOUND_RADIUS)
            val at = real(q.coords)
            val near = here.filter { it !== q && real(it.coords).let { c -> c != at && max(abs(c.x - at.x), abs(c.z - at.z)) <= ZAP_BOUNCE_RANGE } }
            val next = near.filter { it !== s.from }.randomOrNull() ?: near.randomOrNull()
            if (s.back || s.hops >= here.size - 1 || next == null) {
                val roll = if (here.size <= 1) rand(ZAP_SOLO_MIN, ZAP_SOLO_MAX) else rand(0, ZAP_MAX)
                val boots = q.worn[FEET_SLOT]?.id == INSULATED_BOOTS.asRSCM(RSCMType.OBJ)
                hurt(q, if (boots) roll * (100 - ZAP_BOOTS_PERCENT) / 100 else roll, source = v, overhit = true, recoil = false)
                continue
            }
            hurt(q, rand(ZAP_BOUNCE_MIN, ZAP_BOUNCE_MAX), source = v, overhit = true, recoil = false)
            val to = real(next.coords)
            // a jump whose line passes over her stops on her: it hits her and jumps no further (the owner)
            if (crosses(v, at, to)) {
                val vt = p2Ticks(at, center(v))
                projTiles("spotanim.verzik_phase2_lightning", at, center(v), delay = vt * 30, speed = 0, startHeight = 96, endHeight = 96, angle = 12)
                later(vt + 1) { if (verzik === v && phase == 2) hurtVerzik(v, rand(ZAP_THROUGH_MIN, ZAP_THROUGH_MAX)) }
                continue
            }
            val ticks = p2Ticks(at, to)
            d.worldRepo.projAnim(
                ProjAnim(
                    spotanim = "spotanim.verzik_phase2_lightning".asRSCM(RSCMType.SPOTANIM),
                    startHeight = 96,
                    endHeight = 96,
                    startTime = 0,
                    endTime = ticks * 30,
                    angle = 12,
                    progress = 0,
                    sourceIndex = 0,
                    targetIndex = -(next.slotId + 1),
                    startCoord = q.coords,
                    endCoord = next.coords,
                ),
            )
            sparks += Spark(t + ticks, next, q, s.hops + 1, back = next === s.from)
        }
    }

    /** Whether the straight line between two tiles passes over [v]. */
    private fun crosses(v: Npc, a: CoordGrid, b: CoordGrid): Boolean {
        val vr = real(v.coords)
        val steps = max(abs(b.x - a.x), abs(b.z - a.z))
        for (i in 0..steps) {
            val x = a.x + Math.round((b.x - a.x) * i / steps.toDouble().coerceAtLeast(1.0)).toInt()
            val z = a.z + Math.round((b.z - a.z) * i / steps.toDouble().coerceAtLeast(1.0)).toInt()
            if (x in vr.x until vr.x + v.size && z in vr.z until vr.z + v.size) return true
        }
        return false
    }

    private fun armReds(hpAfter: Int) {
        if (phase == 2 && !reds && hpAfter * 100 <= p2Hp * REDS_PCT) redsArmed = true
    }

    private fun hurtVerzik(v: Npc, dmg: Int) {
        armReds(v.hitpoints - dmg)
        v.hitpoints = (v.hitpoints - dmg).coerceAtLeast(1)
        showDamage(v, dmg, v.hitpoints, p2Hp)
        hud()
    }

    private fun bounce(v: Npc, p: Player, under: Boolean) {
        recordAttack(v, 13)
        v.facePlayer(p)
        v.anim("seq.verzik_phase2_attack_melee")
        sound(P2_CAST_SOUND, center(v), P2_SOUND_RADIUS, delay = BOUNCE_CAST_DELAY)
        sound(BOUNCE_SOUND, center(v), P2_SOUND_RADIUS, delay = BOUNCE_SOUND_DELAY)
        hurt(p, rand(0, if (under) STOMP_MAX else BOUNCE_MAX), source = v, delay = 1, overhit = true, recoil = false)
        // thrown the tick after her swing, with the hit: the fly-back, the stun stars, and no step until 6 ticks after
        // landing (the raid recordings, 6 bounces: knocked back 1 tick after her animation, first step 7 after; eating
        // and drinking from 5)
        later(BOUNCE_KNOCK) {
            if (p !in party()) return@later
            knock(v, p, BOUNCE_TILES, slide = true)
            p.spotanim("spotanim.stunned_thieving", height = STUN_SPOT_HEIGHT)
            p.stunInPlace(STUN)
        }
    }

    /**
     * Pushes [p] away from [v] by up to [tiles] free tiles, along the nearest of the 8 directions from her centre to
     * the corner of [p]'s tile (the raid recordings, 4 bounces: beside her east edge's lower tile goes south-east, its
     * upper tile straight east, her north-west corner north-west). The player faces the way they fly.
     */
    private fun knock(v: Npc, p: Player, tiles: Int, slide: Boolean = false) {
        val vr = real(v.coords)
        val here = real(p.coords)
        val octant = Math.floorMod(Math.round(atan2((2.0 * (here.z - vr.z) - v.size), (2.0 * (here.x - vr.x) - v.size)) / (PI / 4)).toInt(), 8)
        val dx = KNOCK_DX[octant]
        val dy = KNOCK_DY[octant]
        var to = here
        for (i in 1..tiles) {
            val n = CoordGrid(to.x + dx, to.z + dy, 0)
            if (!inArena(n) || blocked(n)) break
            to = n
        }
        p.routeDestination.clear()
        if (!slide || to == here) {
            PathingEntityCommon.telejump(p, d.collision, at(to))
            return
        }
        p.anim("seq.human_troll_flyback")
        val face = when {
            dx > 0 -> 1536
            dx < 0 -> 512
            dy > 0 -> 1024
            else -> 0
        }
        PathingEntityCommon.exactMove(p, at(here), at(to), 0, 30, face, d.collision)
    }

    private fun purple(v: Npc, p: Player) {
        recordAttack(v, 16)
        v.anim("seq.verzik_phase2_attack_magic")
        sound(P2_CAST_SOUND, center(v), P2_SOUND_RADIUS)
        // it's thrown at the tile the player she's attacking stood on, and climbs out where it lands
        val tile = real(p.coords)
        val from = center(v)
        val dist = max(1, max(abs(from.x - tile.x), abs(from.z - tile.z)))
        athanatosHealFrom = t + PURPLE_FIRST_HEAL
        // Blert: it always climbs out 6 ticks after the throw (with the crabs that come out at the throw)
        projTiles("spotanim.verzik_phase2_spawn_armouredtank_proj", from, tile, delay = 30, speed = (ATHANATOS_FLIGHT * 30 - 31) / dist, startHeight = P2_START_HEIGHT, endHeight = 5, angle = 0, start = P2_LAUNCH, progress = 64)
        later(ATHANATOS_FLIGHT) {
            if (phase != 2) return@later
            gfx("spotanim.verzik_phase2_spawning", tile)
            athanatos = spawn(ATHANATOS, tile, ATHANATOS_HP)
        }
        crawler(p)
    }

    /**
     * The purple and its poisoning go off at the start of her 4-tick cycle, the tick she'd attack (the sim's P2): it
     * heals her 9-11 each cycle from 8 ticks after she threw it, and once a poisoned hit has gone in it never heals
     * again and bursts on her for 65-75 at the start of her next cycle. Through her shield it idles.
     */
    private fun athanatosTick(v: Npc) {
        if (summoning >= 0 && t - summoning < SUMMON_TICKS) return
        if (t < nextAttack) return
        val a = athanatos
        if (purplePopAt in 0..t) {
            purplePopAt = -1
            a?.takeIf { it.isSlotAssigned }?.let { globule(it, v) }
            heldPurple?.takeIf { it.isSlotAssigned }?.let { crab ->
                crab.hitpoints = 0
                val seq = crab.visType.paramOrNull(org.rsmod.api.config.refs.params.death_anim)?.id
                val length = seq?.let { dev.openrune.ServerCacheManager.getAnim(it)?.tickDuration } ?: 1
                seq?.let { crab.anim(dev.openrune.rscm.RSCM.getReverseMapping(RSCMType.SEQ, it)) }
                later(length.coerceAtLeast(1)) { despawn(crab) }
            }
            heldPurple = null
            val d = rand(PURPLE_POP_MIN, PURPLE_POP_MAX)
            v.hitpoints = (v.hitpoints - d).coerceAtLeast(2)
            showDamage(v, d, v.hitpoints, p2Hp, hitmark = org.rsmod.api.config.refs.done.hitmark_groups.poison_damage)
            hud()
            return
        }
        if (a == null) return
        if (!a.isSlotAssigned || a.hitpoints <= 0) {
            athanatos = null
            return
        }
        if (t < athanatosHealFrom) return
        globule(a, v)
        healNpc(v, rand(PURPLE_HEAL_MIN, PURPLE_HEAL_MAX))
    }

    private fun globule(crab: Npc, v: Npc) {
        projTiles("spotanim.verzik_phase2_poisonglobule", real(crab.coords), center(v), delay = GLOBULE_FLIGHT, speed = 0, startHeight = 20, endHeight = 280, angle = 2, start = 3)
    }

    private fun summonReds(v: Npc) {
        summoning = t
        nextAttack = t + SUMMON_TICKS
        v.anim("seq.verzik_phase2_heal")
        sound(HEAL_SOUND, center(v), HEAL_SOUND_RADIUS, delay = HEAL_SOUND_DELAY)
        // one red a cycle in a solo (west); with two or more players alive, one west and one east (Blert's tiles)
        val tiles = listOf(CoordGrid(P2_X - 4, P2_Y + 1, 0), CoordGrid(P2_X + 4, P2_Y + 1, 0))
        for (tile in tiles.take(if (alivePlayers() >= 2) 2 else 1)) {
            val r = spawn(RED, tile, hp(RED_HP * (team + 3).coerceIn(6, 8) / 8, ENTRY_RED_HP))
            // the spawn animation a tick on, once the client has the crab
            later(1) { if (r.isSlotAssigned) r.anim(RED_SPAWN_SEQ) }
            redBorn[r] = t
            redHome[r] = tile
            redCrabs += r
        }
        if (redsAt < 0) mes("Verzik Vitur summons her Nylocas!")
        redsAt = t
    }

    private fun alivePlayers(): Int = party().size

    /**
     * The reds pop (their death animation) 40 ticks after the summon (r40) and heal her on r41 for what they have left,
     * after that tick's damage queue: a swing on r40 lands first, so if it takes her down the heal still shows but she
     * dies (the sim's reds rules). [late] runs after the tick's npc and player processing, which is that order.
     */
    override fun late() {
        // overkilled she ends a phase on the killing hit's tick, else on the room's next step ([overkilled]; tob-recorder:
        // her P1 end with the killing splat 10 of 10 and a tick on 11 of 12, her P2 end 16 of 16 and 4 of 5, her P3 death
        // 15 of 15 and 2 of 2); that tick's step has been
        val v3 = verzik
        val over = dead < 0 && t > 0 && v3 != null && v3.hitpoints <= 1 && overkilled(v3)
        if (over && phase == 1) p1End(v3!!, t - 1)
        if (over && phase == 3) p3Die(v3!!, t - 1, specialUntil >= 0 && webSpinAt >= webStart && webStart >= 0)
        lateRest()
        // P2's end waits for the tick's heals: one landing with the kill still shows
        if (over && phase == 2 && dead < 0) p2End(v3!!, t - 1)
    }

    private fun lateRest() {
        if (phase == 3 && dead < 0) walkIntoWebs()
        urnsLand()
        if (bloodHeals > 0) {
            val v = verzik
            if (v != null && phase == 2 && dead < 0 && !p2Killed) {
                if (v.hitpoints <= 1) p2Killed = true else healNpcLate(v, bloodHeals)
            }
            bloodHeals = 0
        }
        val now = t
        if (redHeals.none { it.first <= now }) return
        val v = verzik ?: return redHeals.clear()
        if (phase != 2 || dead >= 0) return redHeals.clear()
        if (v.hitpoints <= 1) p2Killed = true
        for ((_, r) in redHeals.filter { it.first <= now }) {
            // the red is gone two ticks after its pop, so its heal can't wait on it still being there
            if (r.hitpoints <= 0) continue
            healNpcLate(v, r.hitpoints)
            r.hitpoints = 0
        }
        redHeals.removeAll { it.first <= now }
    }

    private fun redsTick(v: Npc) {
        val it = redCrabs.iterator()
        while (it.hasNext()) {
            val r = it.next()
            if (!r.isSlotAssigned) {
                redBorn.remove(r)
                redHome.remove(r)
                redGoal.remove(r)
                it.remove()
                continue
            }
            if (r.hitpoints <= 0) continue
            val age = t - (redBorn[r] ?: t)
            if (age >= RED_POP_AT) {
                projTiles(RED_HEAL_PROJ, center(r), center(v), speed = RED_HEAL_SPEED, startHeight = 40, endHeight = 100)
                redHeals += t to r
                r.routeDestination.clear()
                r.anim(RED_POP_SEQ)
                later(RED_LIFE - RED_POP_AT) { if (r.isSlotAssigned) despawn(r) }
                redBorn.remove(r)
                it.remove()
                continue
            }
            if (r.vars["varn.freeze_end_clock"] > d.mapClock.cycle) continue
            wander(r, age)
        }
    }

    /**
     * A red's wander, the game's NPC random walk round where it was summoned (Blert: never more than 3 tiles from it, so it
     * stays on its own side and never comes under her): standing, each tick a 1 in 8 chance of a new spot, walked to a tile a
     * tick diagonal-first.
     */
    private fun wander(r: Npc, age: Int) {
        val home = redHome[r] ?: return
        val here = real(r.coords)
        val goal = redGoal[r]
        if (goal != null && goal != here) {
            if (!stepToward(r, goal.x, goal.z) { underHer(it, r.size) }) redGoal.remove(r)
            return
        }
        redGoal.remove(r)
        if (age < RED_STILL || rand(RED_WANDER_CHANCE) != 0) return
        val to = CoordGrid(home.x + rand(-RED_RANGE, RED_RANGE), home.z + rand(-RED_RANGE, RED_RANGE), 0)
        if (to == here || !inArena(to) || underHer(to, r.size)) return
        redGoal[r] = to
        stepToward(r, to.x, to.z) { underHer(it, r.size) }
    }

    /** A red of [size] on [c] would be under her (they never walk under her, the owner). */
    private fun underHer(c: CoordGrid, size: Int): Boolean {
        val v = verzik ?: return false
        val vr = real(v.coords)
        return c.x < vr.x + v.size && c.x + size > vr.x && c.z < vr.z + v.size && c.z + size > vr.z
    }

    private fun bloodBlast(v: Npc, p: Player) {
        recordAttack(v, 17)
        v.facePlayer(p)
        v.anim("seq.verzik_phase2_attack_magic")
        sound(P2_CAST_SOUND, center(v), P2_SOUND_RADIUS)
        val ticks = p2Ticks(center(v), real(p.coords))
        val lands = proj("spotanim.verzik_phase2_bloodproj", v, p, delay = P2_LAUNCH, speed = 0, offset = ticks * 30 - P2_LAUNCH, startHeight = P2_START_HEIGHT, endHeight = 96, angle = 8, progress = P2_START_OFFSET)
        val roll = rand(0, BLOOD_MAX)
        later(lands + 1) {
            val q = p.takeIf { it in party() } ?: return@later
            q.spotanim("spotanim.verzik_phase2_bloodimpact")
            val praying = prays(q, "magic")
            hurt(q, if (praying) 0 else roll, source = v, overhit = true, recoil = false)
            // a 3x3 round the one it hits, like a barrage: only they're hurt, each other player in it heals her again
            val at = real(q.coords)
            val rolls = 1 + party().count { it !== q && real(it.coords).let { c -> max(abs(c.x - at.x), abs(c.z - at.z)) <= 1 } }
            val heal = (1..rolls).sumOf { rand(0, BLOOD_HEAL_MAX) / 2 }
            // after the tick's hits, as the reds' heal: a swing that takes her down lands first, so it can't save her (the owner)
            bloodHeals += if (praying) heal / 2 else heal
        }
    }

    private var bloodHeals = 0

    private fun p2to3(v: Npc) {
        val since = t - phaseAt
        if (since == T23_AT) {
            despawn(v)
            // the transition form plays her rise (4 ticks); P3 itself comes in standing, free to turn and attack
            val tv = spawn(T23, CoordGrid(P3_X, P3_Y, 0), null)
            tv.anim("seq.verzik_phase3_spawn")
            verzik = tv
        }
        if (since == T23_TICKS) {
            verzik?.let { despawn(it) }
            val nv = spawn(P3, CoordGrid(P3_X, P3_Y, 0), bossHp(P3_HP, ENTRY_P3_HP, team))
            nv.aiTimer(1)
            verzik = nv
            phase = 3
            phaseAt = t
            attacks = 0
            special = 0
            nextAttack = t + P3_FIRST
        }
    }

    /* ---- P3 */

    /** Who she's after in P3: anyone in the raid, picked at random as P3 starts (the owner), again if they're gone. */
    private fun p3Target(): Player? {
        val here = party()
        target?.takeIf { it in here }?.let { return it }
        return here.randomOrNull().also { target = it }
    }

    private fun p3Die(v: Npc, at: Int, spinning: Boolean) {
        dead = at
        v.hitpoints = 0
        v.routeDestination.clear()
        v.anim("seq.verzik_phase3_death_a")
        sound(P3_DEATH_SOUND, center(v), SOUND_RADIUS)
        if (!spinning) unblockWebs()
        tornado?.let { vanish(it) }
        tornado = null
        for (c in crawlers) despawn(c.npc)
        crawlers.clear()
        for (w in webs) {
            for (held in w.holders) held.frozen = false
            w.holders.clear()
        }
    }

    private fun p3(v: Npc) {
        if (v.hitpoints <= 1) {
            // dying in her webs she still throws that tick's volley, and the webs down and her blockers stay till they'd
            // go anyway (the raid recordings: a volley on her death tick 3 of 3, webs left to their time 6 of 6 and all
            // gone 8 ticks on, the blockers 30 after the spin 3 of 3)
            val spinning = specialUntil >= 0 && webSpinAt >= webStart && webStart >= 0
            if (spinning) webVolley(v)
            p3Die(v, t, spinning)
            return
        }
        if (!enraged && enrageDue(t - phaseAt, forcedEnrage(), v.hitpoints, v.baseHitpointsLvl)) enrage(v)
        val p = p3Target() ?: return
        tornadoTick(v, p)
        if (specialUntil >= 0) {
            outStepFor = null
            specialTick(v, p)
            return
        }
        // she doesn't step on the tick her yellows start (tob-recorder: still on it 19 of 19, 4 of them walking the tick before; ours stepped toward a target out of reach)
        val yellows = t >= nextAttack && (attacks + 1) % 5 == 0 && special % 4 == 2
        if (yellows) outStepFor = null
        val dist = if (yellows) 0 else move(v, p)
        if (t < nextAttack) return
        nextAttack = t + if (enraged) P3_EVERY_ENRAGED else P3_EVERY
        attacks++
        // she steps out from under you on a tick she attacks too, unless you're attacking her (the raid recordings: her
        // target newly under her on her attack tick, not on her: stepped out 16 of 17; on her: stayed 265 of 265)
        if (attacks % 5 == 0) {
            // the nylocas come with an ordinary attack; webs, yellows and the green ball take its place (Blert; the
            // raid recordings: her ranged cast is the green ball's own, and her next attack is 12 ticks on, 6 of 7)
            val which = special % 4
            startSpecial(v, p)
            if (which == 3) nextAttack = t + GREEN_BALL_GAP
            if (which != 0) return
        }
        v.facePlayer(p)
        // her first attack of the phase is never her melee, beside her or not; beside her it's her melee about half the
        // time (Blert 20 of 38, the recordings 12 of 34)
        if (dist == 1 && attacks > 1 && chance(P3_MELEE_CHANCE)) {
            v.anim("seq.verzik_phase3_attack_melee")
            recordAttack(v, 19)
            // everyone beside or under her as she swings (the owner); it shows 2 ticks on (the raid recordings: 11 of 11)
            val vr = real(v.coords)
            val struck = party().filter { real(it.coords).let { r -> boxDist(r.x, r.z, vr.x, vr.z, vr.x + v.size - 1, vr.z + v.size - 1) <= 1 } }
            for (q in struck) {
                val roll = rand(0, P3_MELEE_MAX)
                later(P3_MELEE_HITS + 1) { if (q in party()) hurt(q, roll, prayer = "melee", source = verzik, overhit = true) }
            }
            return
        }
        val magic = chance(0.5)
        v.anim(if (magic) "seq.verzik_phase3_attack_magic" else "seq.verzik_phase3_attack_ranged")
        recordAttack(v, if (magic) 21 else 20)
        val max = if (enraged) P3_MAX_ENRAGED else P3_MAX
        val prayer = if (magic) "magic" else "missiles"
        // her magic and ranged go out to everybody (the owner), each their own bolt and roll
        for (q in party()) {
            val lands = bolt(v, q, magic)
            val roll = rand(0, max)
            later(lands + 1) { if (q in party()) hurt(q, if (prays(q, prayer)) roll / 2 else roll, source = verzik, overhit = true) }
        }
    }

    /**
     * Her P3 bolt (the friend's raid recordings, 491): sent on her attack tick from her middle, 400 high and 100 out,
     * leaving 62 cycles on (ranged) or 53 (magic) and flying 15 cycles a tile; it hurts on the tick it arrives, rounded
     * up (3-4 tiles: 4-5 ticks after her attack). Returns the ticks until it hurts.
     */
    private fun bolt(v: Npc, p: Player, magic: Boolean): Int {
        val c = center(v)
        val to = real(p.coords)
        val leaves = if (magic) P3_MAGE_LEAVES else P3_RANGE_LEAVES
        val end = leaves + P3_BOLT_PER_TILE * max(abs(to.x - c.x), abs(to.z - c.z))
        d.worldRepo.projAnim(
            ProjAnim(
                spotanim = (if (magic) "spotanim.verzik_phase3_mageproj" else "spotanim.verzik_phase3_rangeproj").asRSCM(RSCMType.SPOTANIM),
                startHeight = P3_BOLT_START_HEIGHT,
                endHeight = P3_BOLT_END_HEIGHT,
                startTime = leaves,
                endTime = end,
                angle = P3_BOLT_SLOPE,
                progress = P3_BOLT_OUT,
                sourceIndex = 0,
                targetIndex = -(p.slotId + 1),
                startCoord = at(c),
                endCoord = p.coords,
            ),
        )
        return (end + 29) / 30
    }

    private fun startSpecial(v: Npc, p: Player) {
        val which = special % 4
        special++
        when (which) {
            0 -> {
                v.anim("seq.verzik_phase3_attack_summon")
                crawler(p)
            }
            1 -> {
                webStart = t
                webSpinAt = -1
                webWalked = real(v.coords) != CoordGrid(WEB_X, WEB_Y, 0)
                specialUntil = t + WEB_WALK_MAX + WEB_LAST
                v.routeDestination.clear()
                v.resetFaceEntity()
                v.walk(at(WEB_X, WEB_Y))
                recordAttack(v, 22)
            }
            2 -> {
                yellowAt = t
                specialUntil = t + YELLOW_TICKS
                v.resetFaceEntity()
                v.anim("seq.verzik_phase3_attack_powerblast")
                recordAttack(v, 23)
                // a tile and an orb for each player (the owner)
                val tiles = ArrayList<CoordGrid>()
                for (q in party()) {
                    val y = yellowTile(real(q.coords), tiles)
                    tiles += y
                    gfx("spotanim.verzik_powerblast_safezone", y)
                    d.worldRepo.projAnim(
                        ProjAnim(
                            spotanim = "spotanim.verzik_powerblast_projanim_down".asRSCM(RSCMType.SPOTANIM),
                            startHeight = YELLOW_ORB_START_HEIGHT,
                            endHeight = YELLOW_ORB_END_HEIGHT,
                            startTime = YELLOW_ORB_LEAVES,
                            endTime = YELLOW_ORB_LANDS,
                            angle = YELLOW_ORB_SLOPE,
                            progress = 0,
                            sourceIndex = 0,
                            targetIndex = -(q.slotId + 1),
                            startCoord = at(center(v)),
                            endCoord = q.coords,
                        ),
                    )
                }
                yellows = tiles
            }
            else -> greenBall(v, party().randomOrNull() ?: p)
        }
    }

    private fun yellowTile(from: CoordGrid, taken: List<CoordGrid> = emptyList()): CoordGrid {
        repeat(60) {
            val c = CoordGrid(rand(3155, 3180), rand(4300, 4328), 0)
            if (abs(c.x - from.x) + abs(c.z - from.z) >= 4 && inArena(c) && !blocked(c) && c !in taken) return c
        }
        return CoordGrid(from.x + 3, from.z, 0)
    }

    private fun specialTick(v: Npc, p: Player) {
        val left = specialUntil - t
        if (yellows.isNotEmpty()) {
            val since = YELLOW_TICKS - left
            if (since in YELLOW_POOL_AGAIN) for (y in yellows) gfx("spotanim.verzik_powerblast_safezone", y)
            if (left == 1) {
                // each tile shelters the one player on it (two on one tile: one of them)
                val free = yellows.toMutableSet()
                val safe = HashSet<Player>()
                for (q in party()) if (free.remove(real(q.coords))) safe += q
                yellowSafe = safe
                for (q in party()) if (q !in safe) {
                    hurt(q, rand(YELLOW_MIN, YELLOW_MAX), source = v, delay = 1, overhit = true)
                    sound(YELLOW_BLAST_SOUND, real(q.coords), SOUND_RADIUS, delay = YELLOW_BLAST_SOUND_DELAY)
                }
            }
            if (left <= 0) {
                for (q in yellowSafe) if (q in party()) {
                    q.spotanim("spotanim.verzik_powerblast_protection")
                    q.mes("The power resonating here protects you from the blast.")
                }
                yellowSafe = emptySet()
                yellows = emptyList()
                // she takes her target back as the blast ends and tracks them till her next attack (the raid recordings)
                v.facePlayer(p)
                endSpecial(YELLOW_AFTER)
                // and moves on this same tick (Blert: her first step after yellows 14 ticks on, 46 of 47)
                move(v, p)
            }
            return
        }
        if (webSpinAt < 0) spinWhenThere(v, p)
        webVolley(v)
        if (webSpinAt >= 0) WEB_TURNS.indexOf(t - webSpinAt).takeIf { it >= 0 }?.let { webTurn(v, it + 1) }
        // her last web tick: she takes you back as her target (the raid recordings: 30 ticks from the spin, 13 of 13),
        // moves again from here, and attacks 10 ticks on - 5 if the 20% procs on this tick
        if (left <= 0) {
            v.facePlayer(p)
            endSpecial(if (enragedAt == t) P3_EVERY_ENRAGED else POST_WEBS_GAP)
            // and steps on this same tick toward a target out of reach or on her corner (the raid recordings: 4 of 4),
            // not out from under one (1 of 1 a tick later)
            move(v, p)
            outStepFor = null
        }
    }

    /**
     * Her step this tick, which never holds up her attack: toward you when you're out of reach - Blert: from her
     * south-west tile, not her middle (173 of 190 chase steps; the rest blocked) - and, with you under her, a step out
     * a random way on the first tick she sees you there (Blert: 54 of 54 steps out came on that tick, none a tick
     * later) unless your last click is a red one, on anything (it keeps her still; a walk-here doesn't). The step out
     * is taken in [afterInput], once this tick's clicks are in, so a red click on the tick you arrive still holds her.
     */
    private fun move(v: Npc, p: Player): Int {
        val here = real(p.coords)
        val vr = real(v.coords)
        val dist = boxDist(here.x, here.z, vr.x, vr.z, vr.x + v.size - 1, vr.z + v.size - 1)
        outStepFor = null
        val corner = dist == 1 && here.x !in vr.x until vr.x + v.size && here.z !in vr.z until vr.z + v.size
        if (v.vars["varn.freeze_end_clock"] > d.mapClock.cycle) return if (corner) 2 else dist
        // she stands where she came in until her first attack, wherever her target is (Blert: still on 927 of 927 such
        // ticks, 12 with her target out of reach)
        if (attacks == 0) return if (corner) 2 else dist
        if (dist > 1) stepToward(v, here.x, here.z)
        if (corner) {
            // on her corner: she steps to have you beside her, east or west first (the owner; recorded twice) - and
            // can't melee you from the diagonal if she can't
            val dx = sign(here.x - vr.x)
            val dz = sign(here.z - vr.z)
            return if (stepToward(v, vr.x + dx, vr.z) || stepToward(v, vr.x, vr.z + dz)) 1 else 2
        }
        if (dist == 0 && !redClicking(p)) outStepFor = p
        return dist
    }

    /** Runs after this tick's clicks are read, before she moves: her step out from under [outStepFor]. */
    fun afterInput(v: Npc) {
        val p = outStepFor ?: return
        outStepFor = null
        if (v !== verzik || specialUntil >= 0 || redClicking(p) || v.routeDestination.isNotEmpty()) return
        val vr = real(v.coords)
        val here = real(p.coords)
        if (boxDist(here.x, here.z, vr.x, vr.z, vr.x + v.size - 1, vr.z + v.size - 1) != 0) return
        for ((x, z) in OUT_STEPS.shuffled()) if (stepToward(v, vr.x + x, vr.z + z)) break
    }

    /**
     * A volley of webs (the friend's raid recordings, 20 web phases, 1,584 webs): three, each on its own tile within
     * -3..+2 of yours on both axes (97.8% within 3 of where you stood), never under her; each lands 30 cycles per 2
     * tiles from her middle, rounded down (1,584 webs: 4-5 tiles 60, 6-7 90, 8-9 120) and is a web from the tick it
     * lands.
     */
    private fun volley(v: Npc, p: Player) {
        val here = real(p.coords)
        val vr = real(v.coords)
        val c = center(v)
        val tiles = HashSet<CoordGrid>()
        repeat(30) {
            if (tiles.size == WEB_PER_VOLLEY) return@repeat
            val tile = CoordGrid(here.x + rand(WEB_SPREAD_MIN, WEB_SPREAD_MAX), here.z + rand(WEB_SPREAD_MIN, WEB_SPREAD_MAX), 0)
            val under = boxDist(tile.x, tile.z, vr.x, vr.z, vr.x + v.size - 1, vr.z + v.size - 1) == 0
            if (!under && inArena(tile) && !blocked(tile)) tiles += tile
        }
        for (tile in tiles) {
            val lands = max(abs(tile.x - c.x), abs(tile.z - c.z)) / 2
            projTiles("spotanim.verzik_p3_web_proj", c, tile, delay = lands * 30, speed = 0, startHeight = WEB_START_HEIGHT, endHeight = 0, angle = WEB_SLOPE, start = WEB_LAUNCH)
            later(lands + 1) { web(tile) }
        }
    }

    /**
     * Webs: she walks to the middle first (Blert: always to 3165,4309, 0-4 steps from the attack tick; no player hits
     * her on the way) and can't be attacked until she's there. Then she spins and her tiles block players: whoever is
     * under her is pushed out, no one beside her. She spins the tick after she gets there (the recordings: 19 of 20),
     * throws from 4 ticks in to 30 (the recordings: 27 volleys), moves again 30 ticks in and attacks 40 ticks in (16 of 22 whole web phases).
     */
    private fun spinWhenThere(v: Npc, p: Player) {
        val vr = real(v.coords)
        if (vr != CoordGrid(WEB_X, WEB_Y, 0) && t - webStart < WEB_WALK_MAX) return
        webSpinAt = t
        // walked to the middle first, she spins the tick after she gets there but throws from 3 ticks after the spin, not
        // 4 (the raid recordings: 2 of 2 walked, 12 of 12 already there at +4); the last volley is +30 either way
        webFirst = if (webWalked) WEB_FIRST_VOLLEY - 1 else WEB_FIRST_VOLLEY
        specialUntil = t + WEB_LAST
        v.routeDestination.clear()
        v.anim("seq.verzik_phase3_attack_webspin")
        // an invisible blocking loc on each of her tiles, as the game puts down (the raid recordings: 49 of loc 26209 on
        // the spin, gone 30 ticks on, 13 of 13): the client then knows her tiles are solid and draws a run round her
        // corner as two steps, where server-side collision alone left it a straight diagonal through her
        for (x in 0 until v.size) for (z in 0 until v.size) {
            webBlockers += loc(WEB_SPIN_BLOCKER, CoordGrid(vr.x + x, vr.z + z, 0), shape = LocShape.CentrepieceStraight)
        }
        for (q in party()) {
            val here = real(q.coords)
            if (boxDist(here.x, here.z, vr.x, vr.z, vr.x + v.size - 1, vr.z + v.size - 1) == 0) pushOut(v, q)
        }
    }

    /** Each volley at the next player in the party's order (the owner). */
    private fun webVolley(v: Npc) {
        if (webSpinAt < 0 || t - webSpinAt !in webFirst..WEB_LAST_VOLLEY) return
        val order = party()
        if (order.isNotEmpty()) volley(v, order[(t - webSpinAt - webFirst) % order.size])
    }

    /** Puts [p] on the nearest open tile just outside [v]. */
    private fun pushOut(v: Npc, p: Player) {
        val vr = real(v.coords)
        val here = real(p.coords)
        val out = (vr.x - 1..vr.x + v.size).flatMap { x -> (vr.z - 1..vr.z + v.size).map { z -> CoordGrid(x, z, 0) } }
            .filter { boxDist(it.x, it.z, vr.x, vr.z, vr.x + v.size - 1, vr.z + v.size - 1) == 1 && inArena(it) && !blocked(it) }
            .minByOrNull { max(abs(it.x - here.x), abs(it.z - here.z)) } ?: return
        p.routeDestination.clear()
        PathingEntityCommon.telejump(p, d.collision, at(out))
    }

    /**
     * Spinning, she turns an eighth of the way round every 2-3 ticks, to the same headings every time (the raid
     * recordings, 13 web phases: south-west 3 ticks after the spin, west at 5, ... south-west again at 23, west at 25,
     * north-west at 28).
     */
    private fun webTurn(v: Npc, step: Int) {
        val (dx, dz) = HEADINGS[step % HEADINGS.size]
        val c = center(v)
        v.faceSquare(at(c.x + dx * WEB_TURN_REACH, c.z + dz * WEB_TURN_REACH))
    }

    private fun endSpecial(next: Int) {
        unblockWebs()
        specialUntil = -1
        nextAttack = t + next
    }

    /** While she spins webs in the middle no one can stand under her. */
    private fun unblockWebs() {
        for (l in webBlockers) delLoc(l)
        webBlockers.clear()
    }

    override fun onCleanup() {
        unblockWebs()
        clearDawnbringers()
    }

    /**
     * A web lands. It grips whoever still stands on it a tick later (the raid recordings: the grip message the tick
     * after the web shows), so stepping off as it lands gets you clear.
     */
    private fun web(tile: CoordGrid) {
        if (dead >= 0 || phase != 3 || webs.any { real(it.npc.coords) == tile }) return
        val n = spawn(WEB, tile, WEB_HP)
        val w = Web(n, t, loc(WEB_LOOK, tile, shape = LocShape.CentrepieceStraight))
        sound(WEB_SPAWN_SOUND, tile, WEB_SOUND_RADIUS)
        // a web never blocks the way: the loc's own collision comes straight off (the raid recordings: no web changes
        // its tile's collision, 1,581 of 1,581) - you walk through them, only the one that lands on you holds you
        at(tile).let { d.collision.remove(it.x, it.z, it.level, org.rsmod.routefinder.flag.CollisionFlag.LOC) }
        webs += w
        later(2) {
            if (!n.isSlotAssigned || n.hitpoints <= 0 || dead >= 0) return@later
            for (q in party()) if (!q.frozen && real(q.coords) == tile) grip(w, q)
        }
    }

    private fun grip(w: Web, q: Player) {
        if (q.frozen) return
        if (w.heldAt < 0) w.heldAt = t
        w.holders += q
        q.frozen = true
        q.routeDestination.clear()
        q.mes("The sticky web grips your ankles.")
    }

    /**
     * Ending a step on a live web grips you on that same tick (checked after the tick's movement, from [late]), so you
     * can't step on and off again; running carries you over a tile without stopping on it, so a web you run across
     * doesn't (as Maiden's blood trails). A web catches anyone in the party who stops on it, once it has landed.
     */
    private fun walkIntoWebs() {
        for (q in party()) {
            if (q.frozen) continue
            val here = real(q.coords)
            val w = webs.firstOrNull { it.npc.isSlotAssigned && it.npc.hitpoints > 0 && t - it.born in 1 until WEB_LOOK_LIFE && real(it.npc.coords) == here } ?: continue
            grip(w, q)
        }
    }

    private fun websTick() {
        val it = webs.iterator()
        while (it.hasNext()) {
            val w = it.next()
            val n = w.npc
            val gone = !n.isSlotAssigned || n.hitpoints <= 0
            // the web you see goes at 14 ticks, its NPC at 16 (the raid recordings: 940 of 1,581 webs; 1,134 of 1,584), and
            // whoever it holds is let go as it goes, however long ago it caught them (the recordings: 3 of 3 snaps)
            if (t - w.born == WEB_LOOK_LIFE) delLoc(w.look)
            if (gone || t - w.born >= WEB_LOOK_LIFE) {
                for (held in w.holders) {
                    held.frozen = false
                    if (!gone && held.isSlotAssigned && contains(held.coords)) {
                        // not broken in time: it snaps
                        hurt(held, rand(WEB_SNAP_MIN, WEB_SNAP_MAX))
                        sound(WEB_SNAP_SOUND, real(held.coords), WEB_SOUND_RADIUS)
                        held.mes("The webs grate against your skin as they snap against your ankles.")
                    }
                }
                w.holders.clear()
            }
            if (gone || t - w.born >= WEB_LIFE) {
                if (n.isSlotAssigned) despawn(n)
                delLoc(w.look)
                it.remove()
            }
        }
    }

    /**
     * The green ball (the friend's raid recordings, 7 of 7): her ranged cast, and the ball sent the same tick from her
     * middle, 400 high and 100 out, leaving 62 cycles on and flying 180 whatever the distance (lands 8-9 ticks on).
     */
    private fun greenBall(v: Npc, p: Player) {
        recordAttack(v, 24)
        v.facePlayer(p)
        v.anim("seq.verzik_phase3_attack_ranged")
        mes("<col=0a721f>Verzik Vitur fires a powerful projectile in your direction...</col>")
        val c = center(v)
        val end = GREEN_BALL_LEAVES + GREEN_BALL_FLIGHT
        d.worldRepo.projAnim(
            ProjAnim(
                spotanim = "spotanim.verzik_acidbomb_projanim".asRSCM(RSCMType.SPOTANIM),
                startHeight = GREEN_BALL_START_HEIGHT,
                endHeight = GREEN_BALL_END_HEIGHT,
                startTime = GREEN_BALL_LEAVES,
                endTime = end,
                angle = GREEN_BALL_SLOPE,
                progress = GREEN_BALL_OUT,
                sourceIndex = 0,
                targetIndex = -(p.slotId + 1),
                startCoord = at(c),
                endCoord = p.coords,
            ),
        )
        val lands = (end + 29) / 30
        val passes = party().size
        later(lands) { greenLands(p, listOf(p), passes) }
    }

    /**
     * The green ball reaches [q]: with someone else in the 3x3 round them it bounces on to one of them (at random) -
     * [q] takes [GREEN_PASS_HIT] and the next takes it [GREEN_PASS_TICKS] later (the owner; verzikSim). It can't go
     * straight back (A B A: the second A keeps it) and bounces at most once per player. Otherwise [q] takes it.
     */
    private fun greenLands(q: Player, chain: List<Player>, passes: Int) {
        if (q !in party()) return
        q.spotanim("spotanim.verzik_acidbomb_impact")
        sound(GREEN_BALL_SOUND, real(q.coords), GREEN_BALL_SOUND_RADIUS)
        val at = real(q.coords)
        val pingpong = chain.size >= 3 && chain[chain.size - 3] === q
        val near = party().filter { it !== q && real(it.coords).let { c -> max(abs(c.x - at.x), abs(c.z - at.z)) <= 1 } }
        val next = if (passes > 0 && !pingpong) near.randomOrNull() else null
        // the ball takes no more than the hitpoints you have as it lands, before anything you click that tick: a locator orb
        // then can set off Redemption ahead of it (the owner), and it doesn't hold up the orb as other hits on the way do
        GreenBallHits.due(q, d.mapClock.cycle)
        if (next == null) {
            hurt(q, q.baseHitpointsLvl * 3 / 4, source = verzik)
            return
        }
        hurt(q, GREEN_PASS_HIT, source = verzik)
        projTiles("spotanim.verzik_acidbomb_projanim", at, real(next.coords), delay = GREEN_PASS_TICKS * 30, speed = 0, startHeight = GREEN_BALL_END_HEIGHT, endHeight = GREEN_BALL_END_HEIGHT, angle = GREEN_BALL_SLOPE, target = next)
        later(GREEN_PASS_TICKS) { greenLands(next, chain + next, passes - 1) }
    }

    /**
     * Her 20%: on the hit that takes her there, the shout and her first tornado show that same tick (the raid recordings,
     * 15 of 15) and her next attack is 5 ticks on, sooner or later than it was due; not mid-special (verzikSim).
     */
    private fun enrage(v: Npc) {
        enraged = true
        enragedAt = t
        v.say("I'm not finished with you just yet!")
        if (tornado == null) tornado = spawnTornado(v)
        tornadoAt = -1
        if (specialUntil < 0 && nextAttack > t) nextAttack = t + P3_EVERY_ENRAGED
    }

    /** The P3 tick a whitelisted player in the room set with ::p3 enrage, the leader's first (0: none). */
    private fun forcedEnrage(): Int = party().firstOrNull { it.verzikEnrageAt > 0 && TobWhitelist.contains(it) }?.verzikEnrageAt ?: 0

    private fun tornadoTick(v: Npc, p: Player) {
        if (!enraged) return
        val tor = tornado
        if (tor == null) {
            if (tornadoAt in 0..t) {
                tornado = spawnTornado(v)
                tornadoAt = -1
            }
            return
        }
        val tr = real(tor.coords)
        val here = real(p.coords)
        if (tr == here) {
            val dmg = p.hitpoints / 2
            hurt(p, dmg)
            healNpc(v, dmg * 3)
            v.spotanim("spotanim.verzik_p3_creeper_spot")
            sound(TORNADO_HIT_SOUND, here, P2_SOUND_RADIUS)
            vanish(tor)
            tornado = null
            tornadoAt = t + TORNADO_BACK
            return
        }
        val dx = here.x - tr.x
        val dz = here.z - tr.z
        val m = max(abs(dx), abs(dz))
        // Blert: it steps along the straight line at you, diagonal only when the short side is over half the long one
        // (598 of 645 steps)
        tor.walk(at(tr.x + if (2 * abs(dx) > m) sign(dx) else 0, tr.z + if (2 * abs(dz) > m) sign(dz) else 0))
    }

    /** A tornado walks over anything, her body and her web blockers too (the raid recordings: 289 tornado ticks on her tiles during webs, 9 rooms). */
    private fun spawnTornado(v: Npc): Npc = spawn(TORNADO, tornadoTile(v), null).also { it.moveRestrict = dev.openrune.types.MoveRestrict.NoClip }

    /**
     * Where a tornado comes up: Blert's solos put it beside her, outside her body, anywhere from her edge to six tiles
     * off (it appears there as it is, upright, and starts after you a tick later).
     */
    private fun tornadoTile(v: Npc): CoordGrid {
        val sw = real(v.coords)
        repeat(TORNADO_TRIES) {
            val c = CoordGrid(sw.x + rand(-TORNADO_REACH, v.size - 1 + TORNADO_REACH), sw.z + rand(-TORNADO_REACH, v.size - 1 + TORNADO_REACH), 0)
            val inside = c.x in sw.x until sw.x + v.size && c.z in sw.z until sw.z + v.size
            if (!inside && inArena(c) && !blocked(c)) return c
        }
        return CoordGrid(sw.x - 1, sw.z, 0)
    }

    private fun vanish(tor: Npc) {
        tor.routeDestination.clear()
        tor.anim(TORNADO_DESPAWN_SEQ)
        later(TORNADO_DESPAWN_TICKS) { despawn(tor) }
    }

    /* ---- the nylocas that chase you (P2 and P3) */

    /**
     * A wave of the chasing nylocas: one at the north spot in a solo. With the potato's max crabs on, five, on five of
     * the seven spots Blert's five-man waves use.
     */
    private fun crawler(p: Player) {
        val tiles = when {
            PracticeSettings.allVerzikCrabs(owner) -> CRAWLER_SPOTS
            PracticeSettings.maxVerzikCrabs(owner) -> CRAWLER_SPOTS.shuffled().take(MAX_CRAWLERS)
            else -> listOf(CRAWLER_SPOTS[0])
        }
        for (tile in tiles) {
            val style = "MRG"[rand(3)]
            val n = spawn(NyloLooks.verzikCrawler(style), tile, CRAWLER_HP)
            crawlers += Crawler(n, style, t)
        }
    }

    /**
     * The chasing crabs, as the owner's crab sim has them (frame for frame): they stand for 3 ticks, then step a tile a
     * tick (diagonally when that doesn't put them on your tile) toward the tile you stood on last tick, waiting beside
     * you rather than stepping on. From 5 ticks old, the tick one is right beside you (not diagonally) it locks and never
     * moves again. It faces whoever it chases while it walks, lets go of them as it locks for one fixed heading,
     * which the client turns it to once it has stopped walking (the raid recordings: 51 of 51), and goes off 2 ticks
     * after locking - its own detonate animation, no extra spotanim (73 crabs) - and the blast hurts you by where you stand once that tick has moved you. Gone 3
     * ticks after.
     */
    private fun crawlersTick() {
        val here0 = party()
        if (crawlers.isNotEmpty()) {
            logger.info { "verzik crabs t$t " + crawlers.joinToString(" ") { "${real(it.npc.coords)}@${it.born}${if (it.lockAt >= 0) "L${it.lockAt}" else ""}->${it.target?.username}" } }
        }
        val it = crawlers.iterator()
        while (it.hasNext()) {
            val c = it.next()
            val n = c.npc
            if (!n.isSlotAssigned) {
                it.remove()
                continue
            }
            if (n.hitpoints <= 0) continue
            var here = real(n.coords)
            val age = t - c.born
            // the raid recordings (54 crabs): a target shows as it starts moving, 2 in 3 change it the next tick in a
            // trio (a fresh random pick), and after that it's kept (1 changed again)
            if (age == CRAWLER_FIRST_STEP || age == CRAWLER_FIRST_STEP + 1 || c.target?.let { it !in here0 } != false) {
                if (age >= CRAWLER_FIRST_STEP) c.target = here0.randomOrNull()
            }
            val p = c.target
            if (c.lockAt < 0 && p != null && (!n.faceEntity.isPlayer || n.faceEntity.playerSlot != p.slotId)) n.facePlayer(p)
            if (c.lockAt < 0) {
                val pc = p?.let { real(it.coords) }
                if (pc != null && age >= CRAWLER_FIRST_STEP && !besideCrab(here, pc) && n.vars["varn.freeze_end_clock"] <= d.mapClock.cycle) {
                    val next = crabStep(here, pc)
                    if (next != here) {
                        n.walk(at(next))
                        here = next
                    }
                }
                // someone it isn't chasing sets it off from beside its south-west tile (the owner; not in the recordings)
                val other = here0.any { it !== p && popsFromSouthWest(here, real(it.coords)) }
                if ((age >= CRAWLER_LOCK_AGE && ((pc != null && besideCrab(here, pc)) || other)) || age >= CRAWLER_LIFE) {
                    c.lockAt = t
                    n.pendingFaceAngle = EntityFaceAngle(NyloLooks.VERZIK_CRAWLER_POP_ANGLE)
                    logger.info { "verzik crab t$t lock at $here (age $age, born t${c.born}), player $pc" }
                }
            }
            if (c.lockAt >= 0 && t - c.lockAt == CRAWLER_POP) {
                n.anim(NyloLooks.detonateSeq(c.style))
                val at = here
                logger.info { "verzik crab t$t pop at $here, player ${p?.let { real(it.coords) }}" }
                // the blast is rolled where everyone stands on the pop tick and shows the tick after (the owner; the raid recordings
                // show its 40s and 23s with the detonate itself)
                for (q in party()) {
                    val dmg = crabDamage(at, real(q.coords))?.let { hurt(q, it, source = n) }
                    logger.info { "verzik crab t$t blast from $at, player ${real(q.coords)}, damage $dmg" }
                }
                n.hitpoints = 0
                later(CRAWLER_POP_TICKS) { if (n.isSlotAssigned) despawn(n) }
            }
        }
    }

    /** One step toward [target] for a 2x2 crab at [sw]: diagonal, else along x, else along z - never onto the target. */
    private fun crabStep(sw: CoordGrid, target: CoordGrid): CoordGrid {
        val dx = sign(target.x - sw.x)
        val dz = sign(target.z - sw.z)
        for ((mx, mz) in listOf(dx to dz, dx to 0, 0 to dz)) {
            if (mx == 0 && mz == 0) continue
            val next = CoordGrid(sw.x + mx, sw.z + mz, sw.level)
            if (crabGap(next, target) > 0) return next
        }
        return sw
    }

    /** Tiles between [target] and the 2x2 crab at [sw] (0: under it, 1: beside it). */
    private fun crabGap(sw: CoordGrid, target: CoordGrid): Int {
        val gx = if (target.x < sw.x) sw.x - target.x else if (target.x > sw.x + 1) target.x - sw.x - 1 else 0
        val gz = if (target.z < sw.z) sw.z - target.z else if (target.z > sw.z + 1) target.z - sw.z - 1 else 0
        return max(gx, gz)
    }

    /** West of or south of the 2x2 crab's south-west tile. */
    private fun popsFromSouthWest(sw: CoordGrid, at: CoordGrid): Boolean =
        (at.x == sw.x - 1 && at.z == sw.z) || (at.x == sw.x && at.z == sw.z - 1)

    private fun besideCrab(sw: CoordGrid, target: CoordGrid): Boolean {
        val inX = target.x in sw.x..sw.x + 1
        val inZ = target.z in sw.z..sw.z + 1
        return (inX && (target.z == sw.z - 1 || target.z == sw.z + 2)) || (inZ && (target.x == sw.x - 1 || target.x == sw.x + 2))
    }

    /**
     * A pop's damage by severity ring around the 2x2 crab: under it 46, then 40, 23 and 10 a ring out, to three tiles
     * away. The south-east corner tile of each ring (and of the crab) counts as the next ring out. 23 and 10 are the
     * owner's sim; 40 and 46 aren't in it (40 from a recorded trio pop, 46 a guess).
     */
    private fun crabDamage(sw: CoordGrid, target: CoordGrid): Int? {
        val dx = target.x - sw.x
        val dz = target.z - sw.z
        var ring = crabGap(sw, target)
        if (dx >= 1 && dz <= 0 && dx - 1 == -dz) ring++
        return CRAWLER_RING_DAMAGE.getOrNull(ring)
    }

    /* ---- the room's doors */

    override suspend fun opLoc(name: String, at: CoordGrid, op: Int, access: ProtectedAccess): Boolean {
        if (name == "loc.tob_dungeon_verzik_entrance_door") {
            val here = real(access.player.coords)
            access.telejump(this.at(if (here.z < at.z) CoordGrid(at.x, at.z + 1, 0) else CoordGrid(at.x, at.z - 1, 0)), TeleportType.Exempt)
            return true
        }
        return false
    }

    override fun reset() {
        for (p in listOf(owner) + helpers) {
            if (!p.isSlotAssigned) continue
            p.frozen = false
            p.delay = p.currentMapClock
            p.resetAnim()
        }
        super.reset()
    }

    private var dawnOnFloor: org.rsmod.game.obj.Obj? = null

    /** Restart room here starts you in the middle before P1, with the Dawnbringer taken back off everyone and left on the floor. */
    override fun restart(access: ProtectedAccess, alsoUnderFade: () -> Unit) {
        restartAt(access, CENTRE, alsoUnderFade = {
            for (p in d.players) if (p.isSlotAssigned && contains(p.coords)) takeDawnbringer(p)
            for (p in party()) takeDawnbringer(p)
            dropDawnbringer()
            alsoUnderFade()
        })
    }

    override fun bringBack(access: ProtectedAccess) = moveBack(access, CENTRE)

    /**
     * The rotten tomato's phase starts. 2: the party below her throne as P1 ends, everyone topped up, her P1 death
     * playing out into P2 as in a raid. 3: the party either side of her P2 form on her last hitpoints, doing nothing
     * until the party's first hit, which kills her into P3.
     */
    fun practicePhase(access: ProtectedAccess, to: Int) {
        for (p in d.players) if (p.isSlotAssigned && contains(p.coords)) takeDawnbringer(p)
        practiceStart(access, if (to == 2) P2_PRACTICE_TILES else P3_PRACTICE_TILES) { practiceJump(to) }
    }

    private fun practiceJump(to: Int) {
        val v = verzik ?: return
        if (to == 2) {
            v.hitpoints = 1
            return
        }
        for (pl in pillars) {
            pl.npc?.let { despawn(it) }
            pl.npc = null
            pl.loc?.let { delLoc(it) }
            pl.loc = null
        }
        clearDawnbringers()
        despawn(v)
        showThrone(true)
        val nv = spawn(P2, CoordGrid(P2_X, P2_Y, 0), bossHp(P2_HP, ENTRY_P2_HP, team))
        p2Hp = nv.baseHitpointsLvl
        verzik = nv
        phase = 2
        phaseAt = t
        nv.hitpoints = PRACTICE_LAST_HP
        reds = true
        nextAttack = Int.MAX_VALUE
        practiceHold = true
    }

    /** The tomato's Phase 3: she stands still on her last hitpoints until the party's first hit lands. */
    private var practiceHold = false

    /** The Dawnbringer on the tile the party hits her from in P1 (in the middle of her south side). */
    private fun dropDawnbringer() {
        clearDawnbringers()
        dawnOnFloor = d.objRepo.add(DAWNBRINGER, at(DAWN_TILE), Int.MAX_VALUE)
    }

    /** Every Dawnbringer lying in the arena, the party's dropped ones too. */
    private fun dawnbringersOnFloor(): List<org.rsmod.game.obj.Obj> {
        val id = DAWNBRINGER.asRSCM(dev.openrune.rscm.RSCMType.OBJ)
        val sw = at(CoordGrid(ARENA_MIN_X, ARENA_MIN_Y, 0))
        val ne = at(CoordGrid(ARENA_MAX_X, ARENA_MAX_Y, 0))
        val out = ArrayList<org.rsmod.game.obj.Obj>()
        var x = sw.x and 7.inv()
        while (x <= ne.x) {
            var z = sw.z and 7.inv()
            while (z <= ne.z) {
                d.objRepo.findAll(org.rsmod.map.zone.ZoneKey.from(CoordGrid(x, z, 0))).filterTo(out) { it.type == id }
                z += 8
            }
            x += 8
        }
        return out
    }

    private fun clearDawnbringers() {
        for (o in dawnbringersOnFloor()) d.objRepo.del(o, Int.MAX_VALUE)
        dawnOnFloor = null
    }

    /** One dropped by a player lies for the whole party to pick up, as in the game (a dropped one is only yours here). */
    private fun shareDroppedDawnbringer() {
        for (o in dawnbringersOnFloor()) {
            if (!o.isPrivate) continue
            d.objRepo.del(o, Int.MAX_VALUE)
            dawnOnFloor = d.objRepo.add(DAWNBRINGER, o.coords, Int.MAX_VALUE)
        }
    }

    private fun holdsDawnbringer(p: Player): Boolean {
        val id = DAWNBRINGER.asRSCM(dev.openrune.rscm.RSCMType.OBJ)
        return p.isSlotAssigned && (p.inv.indices.any { p.inv[it]?.id == id } || p.worn.indices.any { p.worn[it]?.id == id })
    }

    private fun takeDawnbringer(p: Player) {
        val id = DAWNBRINGER.asRSCM(dev.openrune.rscm.RSCMType.OBJ)
        for (slot in p.inv.indices) if (p.inv[slot]?.id == id) p.inv[slot] = null
        for (slot in p.worn.indices) if (p.worn[slot]?.id == id) {
            p.worn[slot] = null
            p.rebuildAppearance()
        }
    }

    override fun autoTarget(): Npc? = athanatos?.takeIf { it.isSlotAssigned && it.hitpoints > 0 } ?: redCrabs.firstOrNull { it.isSlotAssigned && it.hitpoints > 0 } ?: verzik?.takeIf { phase == 1 || phase == 2 || phase == 3 }

    override val autoStart: CoordGrid
        get() = CoordGrid(3166, 4321, 0)

    override fun barBoss(): Npc? = verzik

    override fun debug(): String = "verzik ${verzik?.hitpoints} phase $phase attacks $attacks special $special/${specialUntil} reds $reds enraged $enraged crawlers ${crawlers.size} webs ${webs.size} pillars ${pillars.count { it.up }} dawn on floor ${dawnOnFloor?.let { real(it.coords) }}"

    private companion object {
        const val INITIAL = "npc.verzik_initial"
        const val VERZIK_TITLE = "Verzik Vitur"
        const val ASK_LINE = "Back again for more? I admire your perseverance. Shall we begin?"
        const val START_LINE = "Oh I'm going to enjoy this..."
        const val P1 = "npc.verzik_phase1"
        const val T12 = "npc.verzik_phase1_to2_transition"
        const val P2 = "npc.verzik_phase2"
        const val T23 = "npc.verzik_phase2_to3_transition"
        const val P3 = "npc.verzik_phase3"
        const val PILLAR_NPC = "npc.verzik_pillar_npc"
        const val ATHANATOS = "npc.tob_verzik_phase2_armourednylocas"
        const val RED = "npc.tob_verzik_phase2_bloodnylocas"
        const val WEB = "npc.verzik_web_npc"
        const val WEB_LOOK = "loc.verzik_webspin_loc"
        const val WEB_SPIN_BLOCKER = "loc.invisible_type8_blocking"
        const val TORNADO = "npc.tob_verzik_creeper"
        const val THRONE = "loc.tob_dungeon_verzik_throne_empty"

        /** As she climbs down, the throne is an NPC for 3 ticks before the empty throne shows (the recordings: 20 of 20). */
        const val THRONE_NPC = "npc.verzik_throne_npc"
        const val THRONE_NPC_X = 3167
        const val THRONE_NPC_Y = 4324
        const val THRONE_NPC_TICKS = 3
        const val THRONE_TRANSFORMING = "loc.tob_dungeon_verzik_throne_transforming"
        const val THRONE_DOOR = "loc.tob_dungeon_verzik_throne_door_opened"
        const val THRONE_BLANK = "loc.invisible_type8_blocking"
        const val THRONE_TRANSFORM_TICKS = 5
        const val TORNADO_REACH = 6
        const val TORNADO_TRIES = 40
        const val TORNADO_DESPAWN_SEQ = "seq.tob_shadow_projectile_despawn"
        const val TORNADO_DESPAWN_TICKS = 1
        const val DAWNBRINGER = "obj.verzik_special_weapon"
        val CENTRE = CoordGrid(3167, 4315, 0)
        const val ARENA_MIN_X = 3150
        const val ARENA_MAX_X = 3184
        const val ARENA_MIN_Y = 4297
        const val ARENA_MAX_Y = 4334
        const val P1_X = 3166
        const val P1_Y = 4323
        const val P1_SIZE = 5
        val DAWN_TILE = CoordGrid(P1_X + P1_SIZE / 2, P1_Y - 1, 0)
        const val P2_X = 3167
        const val P2_Y = 4313
        const val PRACTICE_LAST_HP = 2
        val P2_PRACTICE_TILES = listOf(CoordGrid(3168, 4322, 0), CoordGrid(3166, 4322, 0), CoordGrid(3170, 4322, 0), CoordGrid(3167, 4321, 0), CoordGrid(3169, 4321, 0))
        val P3_PRACTICE_TILES = listOf(CoordGrid(3166, 4314, 0), CoordGrid(3170, 4314, 0), CoordGrid(3166, 4313, 0), CoordGrid(3170, 4313, 0), CoordGrid(3166, 4315, 0))
        const val P3_X = 3165
        const val P3_Y = 4311
        const val P1_HP = 2000
        const val P2_HP = 3500
        const val P3_HP = 3500
        const val ENTRY_P1_HP = 1200
        const val ENTRY_P2_HP = 1600
        const val ENTRY_P3_HP = 1600

        /**
         * Her first clap 19 ticks after her P1 form appears (Blert: 198 of 200, the form there on tick 0; verzikSim's
         * AUTO_QUEUE_FIRST; the owner), and that is the tick she looks for who a pillar covers. At 18 she looked a tick
         * early: Dawn, then three scythes, then behind the pillar (the main game's opener) got hit, where two Dawns and
         * two scythes didn't (the owner's clips, 4 Dec). The clap's log line ("verzik P1 clap") shows who she saw where.
         */
        const val P1_FIRST = 19
        const val P1_EVERY = 14
        const val P1_MAX = 137
        const val P1_MELEE_CAP = 10
        const val P1_RANGED_CAP = 3
        val PILLAR_HP_BY_TEAM = listOf(450, 400, 350, 300, 250)
        const val PILLAR_HIT_MIN = 40
        const val PILLAR_HIT_MAX = 60
        const val PILLAR_FALL_MIN = 30
        const val PILLAR_FALL_MAX = 60
        const val PILLAR_FALL_SIZE = 5
        const val PILLAR_BLOCKED_TICKS = 6
        const val COLLAPSING_PILLAR = "npc.verzik_collapsing_pillar_npc"
        const val FADING_RUBBLE = "npc.verzik_fading_rubble_npc"
        const val PILLAR_FADE_TICKS = 4
        const val PILLAR_RUBBLE_TICKS = 6
        const val PILLAR_BLOCKER = "loc.invisible_type8_blocking"

        // Transition timings from Blert recordings, counted from the tick the room sees the phase die (one after the
        // killing hit lands): P1 sits dead 3 more ticks, her climb-down form lasts 13 and P2 attacks 3 ticks in; P2's
        // body goes the tick after, the P2-to-P3 form lasts 4 and P3 attacks 6 ticks in
        const val T12_AT = 4
        const val T12_TICKS = 17
        const val P2_FIRST = 3
        const val P2_EVERY = 4
        const val URN_MAX = 44

        /**
         * P2 lightning: 0-48 with two or more alive, 11-14 on the last player standing (the owner's sim; one of the few
         * things that scale to a solo). Insulated boots take 40% off either (the wiki: unless it passes through her).
         */
        const val ZAP_MAX = 48
        const val ZAP_BOUNCE_RANGE = 10
        const val ZAP_BOUNCE_MIN = 3
        const val ZAP_BOUNCE_MAX = 7
        const val ZAP_THROUGH_MIN = 15
        const val ZAP_THROUGH_MAX = 20
        const val ZAP_SOLO_MIN = 11
        const val ZAP_SOLO_MAX = 14
        const val ZAP_BOOTS_PERCENT = 40
        const val INSULATED_BOOTS = "obj.slayer_boots"
        const val FEET_SLOT = 10
        const val ZAP_SHOCK = "spotanim.skeleton_killerwatt_electricshock"
        const val ZAP_SOUND = "synth.killerwatt_electrocute"
        const val P2_NEAR_TICKS = 2
        const val P2_NEAR_TILES = 4
        const val P2_LAUNCH = 21
        const val P2_START_HEIGHT = 280
        const val P2_START_OFFSET = 128
        const val GLOBULE_FLIGHT = 23
        const val P3_RANGE_LEAVES = 62
        const val P3_MAGE_LEAVES = 53
        const val P3_BOLT_PER_TILE = 15
        const val P3_BOLT_START_HEIGHT = 400
        const val P3_BOLT_END_HEIGHT = 100
        const val P3_BOLT_SLOPE = 20
        const val P3_BOLT_OUT = 100
        const val T12_END_Y = 4312

        /** The friend's raid recordings (115 orbs): sent 2 ticks after the clap (112), from her south-west tile + (2, 1). */
        const val P1_WINDUP = 2
        const val P1_FROM_X = 2
        const val P1_FROM_Y = 1
        const val P1_LAUNCH = 20
        const val P1_PER_TILE = 15
        const val P1_START_HEIGHT = 400
        const val P1_END_HEIGHT = 100
        const val P1_PILLAR_END_HEIGHT = 150
        const val P1_SLOPE = 20
        const val PILLAR_HIT_SOUND = "synth.tob_pillar_hit"
        const val P1_IMPACT_SOUND = "synth.tob_verzik_spark_2"
        const val P3_DEATH_SOUND = "synth.tob_verzik_spider_death_1"

        /** How far her sounds carry: her own animations' sound reach in the cache. */
        const val SOUND_RADIUS = 15
        const val CRAWLER_POP_TICKS = 3
        const val CRAWLER_FIRST_STEP = 3
        const val CRAWLER_LOCK_AGE = 5
        const val CRAWLER_POP = 2
        val CRAWLER_RING_DAMAGE = listOf(46, 40, 23, 10)
        const val BOUNCE_MAX = 60
        const val STOMP_MAX = 80
        const val BOUNCE_TILES = 3
        const val STUN = 6
        const val BOUNCE_KNOCK = 1
        const val STUN_SPOT_HEIGHT = 124
        val KNOCK_DX = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1)
        val KNOCK_DY = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)
        /** A crab throw: 1 in 3 an attack once 20 attacks have passed since the last, with no purple alive (the sim). */
        const val PURPLE_COOLDOWN = 20
        const val PURPLE_CHANCE = 1.0 / 3
        const val ATHANATOS_HP = 50
        const val ATHANATOS_FLIGHT = 6
        const val PURPLE_FIRST_HEAL = 8
        const val POISON_QUEUED = 1
        const val POISON_AURA_HEIGHT = 64
        const val PURPLE_HEAL_MIN = 9
        const val PURPLE_HEAL_MAX = 11
        const val PURPLE_POP_MIN = 65
        const val PURPLE_POP_MAX = 75
        const val REDS_PCT = 35
        /** Her attacks among the reds that are blood (tob-recorder, 19 rooms: 195 of 247). */
        const val RED_BLOOD_CHANCE = 0.75
        const val RED_CYCLE = 44
        const val REDS_LAST_ATTACK = 36
        const val RED_STILL = 3
        const val RED_WANDER_CHANCE = 8
        const val RED_RANGE = 3
        const val RED_LIFE = 42
        const val RED_SPAWN_SEQ = "seq.elemental_spawn"
        const val RED_POP_SEQ = "seq.elemental_death"
        const val RED_POP_AT = 40
        const val RED_HEAL_PROJ = "spotanim.verzik_phase2_bloodproj"
        const val RED_HEAL_SPEED = 4
        const val SUMMON_TICKS = 12
        const val SHIELD_TICKS = 10
        const val RED_HP = 200

        /** Not recorded; scaled from the Maiden crabs (75 a solo on Normal, 16 on Entry). */
        const val ENTRY_RED_HP = 32
        const val BLOOD_MAX = 45

        /** Her heal rolls 0-47 and she takes half of it, halved again through Protect from Magic. */
        const val BLOOD_HEAL_MAX = 47
        /** P2's death to her rise and to P3 standing (tob-recorder, 6 of 6: the rise form 2 ticks on, P3 6). */
        const val T23_AT = 2
        const val T23_TICKS = 6
        const val P3_FIRST = 6
        const val P3_EVERY = 7
        const val P3_EVERY_ENRAGED = 5
        const val GREEN_BALL_GAP = 12

        /** Her P2 sounds (the raid recordings: her cast 424 of 424, the bounce 16 of 16, the heal 25 of 25). */
        const val P2_CAST_SOUND = "synth.peak_winch"
        const val P2_SOUND_RADIUS = 10

        /** Her P2 reach from her body (the raid recordings: attacks at 9 tiles; 10 assumed). */
        const val P2_RANGE = 10
        const val BOUNCE_CAST_DELAY = 10
        const val BOUNCE_SOUND = "synth.100_cauldron_explodes"
        const val BOUNCE_SOUND_DELAY = 25
        const val HEAL_SOUND = "synth.penance_spawn_spawn"
        const val HEAL_SOUND_RADIUS = 7
        const val HEAL_SOUND_DELAY = 10
        const val P3_MELEE_HITS = 2
        const val P3_MELEE_CHANCE = 0.5
        const val GREEN_BALL_LEAVES = 62
        const val GREEN_BALL_FLIGHT = 180
        const val GREEN_PASS_HIT = 7
        const val GREEN_PASS_TICKS = 8
        const val GREEN_BALL_START_HEIGHT = 400
        const val GREEN_BALL_END_HEIGHT = 120
        const val GREEN_BALL_SLOPE = 20
        const val GREEN_BALL_OUT = 100
        const val GREEN_BALL_SOUND = "synth.bk_explosion"
        const val GREEN_BALL_SOUND_RADIUS = 8
        const val YELLOW_BLAST_SOUND = "synth.tob_verzik_spark_2"
        const val YELLOW_BLAST_SOUND_DELAY = 30
        const val WEB_SPAWN_SOUND = "synth.tob_nylocas_web_spawn"
        const val WEB_SNAP_SOUND = "synth.snap"
        const val WEB_SOUND_RADIUS = 7
        const val TORNADO_HIT_SOUND = "synth.tob_verzik_vampire_heal"
        const val P3_MAX = 33
        const val P3_MAX_ENRAGED = 34
        const val P3_MELEE_MAX = 63
        const val WEB_X = 3165
        const val WEB_Y = 4309

        /** A safety stop only: she always walks to the web tile, however far (the raid recordings, 24 of 24). */
        const val WEB_WALK_MAX = 20

        /** She's free to move again 30 ticks after the spin (the raid recordings) and attacks 10 after that. */
        const val WEB_LAST = 30
        const val WEB_FIRST_VOLLEY = 4
        const val WEB_LAST_VOLLEY = 30
        private val WEB_TURNS = listOf(3, 5, 8, 10, 13, 15, 18, 20, 23, 25, 28)
        const val WEB_TURN_REACH = 8

        /** Her headings an eighth apart, from south (orientation 0) round through west (512), north and east. */
        private val HEADINGS = listOf(0 to -1, -1 to -1, -1 to 0, -1 to 1, 0 to 1, 1 to 1, 1 to 0, 1 to -1)
        const val WEB_PER_VOLLEY = 3
        const val WEB_SPREAD_MIN = -3
        const val WEB_SPREAD_MAX = 2
        const val WEB_LAUNCH = 5
        const val WEB_START_HEIGHT = 350
        const val WEB_SLOPE = 15
        const val POST_WEBS_GAP = 10
        private val OUT_STEPS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
        const val WEB_HP = 10
        const val WEB_LIFE = 16
        const val WEB_LOOK_LIFE = 14
        const val WEB_SNAP_MIN = 40
        const val WEB_SNAP_MAX = 60

        /**
         * Yellows (the friend's raid recordings, 14): the orb is thrown at you as she starts, 1000 high, leaving 261
         * cycles on and landing at 405, as the protection shows on you (tick 14); the pool is lit at 0, 2, 5, 8 and 11.
         */
        const val YELLOW_TICKS = 14
        const val YELLOW_ORB_LEAVES = 261
        const val YELLOW_ORB_LANDS = 405
        const val YELLOW_ORB_START_HEIGHT = 1000
        const val YELLOW_ORB_END_HEIGHT = 120
        const val YELLOW_ORB_SLOPE = 50
        private val YELLOW_POOL_AGAIN = setOf(2, 5, 8, 11)

        /**
         * Her first attack after the yellows land: 21 ticks after they start (Blert, 28 of 30 yellows, with tornadoes out or
         * not; the other two a 20% proc), so you can hit her from 14 on (Blert's earliest player attacks; the owner, 12/12:
         * both were a tick late).
         */
        const val YELLOW_AFTER = 7

        /**
         * You can hit her again this many ticks before her first attack after the yellows: two swings, then under her as
         * the second goes off (the raid recordings, 9 of 11; the owner).
         */
        const val YELLOW_FIRST_HIT_LEAD = 6
        const val YELLOW_MIN = 40
        const val YELLOW_MAX = 80
        const val TORNADO_BACK = 16
        const val CRAWLER_HP = 11
        const val MAX_CRAWLERS = 5
        private val CRAWLER_SPOTS = listOf(
            CoordGrid(P2_X, P2_Y + 7, 0),
            CoordGrid(3177, 4319, 0),
            CoordGrid(3176, 4315, 0),
            CoordGrid(3179, 4310, 0),
            CoordGrid(3157, 4315, 0),
            CoordGrid(3157, 4311, 0),
            CoordGrid(3166, 4308, 0),
        )
        // never beside its target (frozen) a crab detonates 26 ticks after it came (the raid recordings: 2 of 2)
        const val CRAWLER_LIFE = 24

        /** Her death (the raid recordings, 14 kills): the bat 2 ticks after she falls (9 of 14), gone 6 ticks after it
         *  (14 of 14), and the throne opens as it goes. */
        const val DEATH_B_AT = 2
        const val DEATH_B_TICKS = 6
        const val DEATH_TICKS = DEATH_B_AT + DEATH_B_TICKS
        const val DEATH_BAT = "npc.verzik_death_bat"

        val PILLARS = listOf(3161 to 4318, 3161 to 4312, 3161 to 4306, 3173 to 4318, 3173 to 4312, 3173 to 4306)
    }
}

private var Player.throneVisible by boolVarBit("varbit.tob_verzik_throne_visible")

/** Verzik's P2 bounce roll (the owner, his sim). */
internal object VerzikBounce {
    /** Her chance to bounce when only part of the team stands beside her. */
    const val PARTIAL_CHANCE = 0.5

    /**
     * Who she bounces, if anyone: one of [beside] always when that's the whole [team], on [half] when it's part of it,
     * never when nobody is.
     */
    fun <T> bounced(beside: List<T>, team: Int, half: () -> Boolean, pick: (List<T>) -> T): T? =
        if (beside.isEmpty() || (beside.size < team && !half())) null else pick(beside)
}

private const val ENRAGE_PCT = 20

/** A [forced] P3 tick is the only thing that enrages her; with none set (0), a fifth of her health. */
internal fun enrageDue(p3Tick: Int, forced: Int, hitpoints: Int, base: Int): Boolean =
    if (forced > 0) p3Tick >= forced else hitpoints * 100 <= base * ENRAGE_PCT
