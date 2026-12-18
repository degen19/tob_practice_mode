package org.rsmod.content.raids.tob.solo

import dev.openrune.rscm.RSCM
import dev.openrune.rscm.RSCMType
import org.rsmod.api.instances.InstanceSession
import org.rsmod.api.player.righthand
import org.rsmod.content.raids.tob.bloat.BloatRoom
import org.rsmod.content.raids.tob.commands.TobWhitelist
import org.rsmod.content.raids.tob.commands.bloatDetails
import org.rsmod.content.raids.tob.commands.bloatTurnAt
import org.rsmod.content.raids.tob.commands.bloatDownAt
import org.rsmod.api.player.output.mes
import org.rsmod.content.raids.tob.bloat.BloatRules
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.hit.Hit
import org.rsmod.game.loc.LocAngle
import org.rsmod.map.CoordGrid

/**
 * The Pestilent Bloat, solo (1500 hitpoints): the practice room's Bloat ([BloatRoom]) - his walk round the tank, turns,
 * speed by hitpoints, downs, stomp, falling hands and flies - in the raid. You come in at the east barrier and leave by
 * the west one once he's dead.
 */
class BloatSolo(owner: Player, session: InstanceSession, d: SoloDeps, origin: CoordGrid, copyBase: CoordGrid) :
    SoloRoom(TobRoom.BLOAT, owner, session, d, origin, copyBase) {
    override val entry = CoordGrid(3305, 4447, 0)
    override val deadSpots = listOf(CoordGrid(3295, 4459, 0), CoordGrid(3296, 4459, 0), CoordGrid(3295, 4436, 0), CoordGrid(3296, 4436, 0))
    override val chest = CoordGrid(3308, 4449, 0) to LocAngle.West

    override fun inArena(c: CoordGrid): Boolean = BloatRules.inRoom(c.x - BASE_X, c.z - BASE_Y) && !BloatRules.inTank(c.x - BASE_X, c.z - BASE_Y)

    private lateinit var bloat: Npc
    lateinit var room: BloatRoom
        private set
    private var dead = -1

    override fun build() {
        dead = -1
        val hp = hp(BloatRules.hitpoints(1), entryHp(ENTRY_HP))
        bloat = spawn(NPC, CoordGrid(BASE_X + 8, BASE_Y + 8, 0), hp)
        val region = checkNotNull(d.instances.regionOf(session))
        room = BloatRoom(session, bloat, at(BASE_X, BASE_Y), d.random, d.worldRepo, d.playerHits, d.collision, hp, region.southWest, region.northEast)
        room.worldQueues = d.queues
        room.entry = entryMode
        // a whitelisted player's set turn and down tick (the leader's first), told to the whitelisted as the room opens
        val party = (listOf(owner) + helpers).filter { it.isSlotAssigned }
        val setter = party.firstOrNull { TobWhitelist.contains(it) && it.bloatDetails() != null }
        if (setter != null) {
            room.turnAt = setter.bloatTurnAt
            room.downOn = setter.bloatDownAt
            val details = setter.bloatDetails()!!
            for (q in party) if (TobWhitelist.contains(q)) q.mes(if (q === setter) details else "${setter.displayName}'s $details")
        }
        val (sx, sy) = room.sw
        bloat.telejump(d.collision, at(BASE_X + sx, BASE_Y + sy))
    }

    /** He's sized for the party that comes in (Normal: 1500 up to a trio, 1750 in a four, 2000 in a five). */
    override fun onStart() {
        val team = 1 + helpers.size
        room.resize(hp(BloatRules.hitpoints(team), entryHp(ENTRY_HP, team)))
    }

    /** The bloat, for a crew. */
    val boss: Npc
        get() = bloat

    override fun floor(npc: Npc): Int? = if (npc === bloat && dead < 0) 1 else null

    override fun land(npc: Npc, hit: Hit): Int? {
        if (npc !== bloat) return null
        if (dead >= 0) return 0
        attacker(hit)?.let { p -> pending.remove(p)?.let { swing(p, it, hit.righthandType()?.let { w -> RSCM.getReverseMapping(RSCMType.OBJ, w.id) }) } }
        val dealt = room.land(hit.damage, byPlayer = hit.isFromPlayer)
        if (HIT_TRACE) println("bloathit t${room.t} down ${room.down} dmg ${hit.damage} dealt $dealt by ${attacker(hit)?.username}")
        return dealt
    }

    /** He patrols his loop before the room starts, as in the game. */
    override fun idle() {
        if (dead < 0) room.tick(emptyList())
    }

    override fun step() {
        if (dead >= 0) {
            if (t - dead == DEATH_TICKS) {
                despawn(bloat)
                cleared = true
                mes("The way on is open: leave by the west barrier for the Nylocas.")
            }
            return
        }
        if (bloat.hitpoints <= 1) {
            die(t)
            return
        }
        val was = room.mode
        recordSwings()
        room.tick((listOf(owner) + helpers).filter { it.isSlotAssigned })
        if (room.mode != was) recordEvent(if (room.mode == BloatRoom.Mode.Down) 110 else 111, "\"bloatDown\":{}")
        recordHands()
    }

    /**
     * Overkilled he dies on the killing hit's tick, else on the room's next step ([overkilled]; tob-recorder, 62 rooms:
     * death animation with the killing splat 47 of 47, a tick on 15 of 15; gone 3 ticks after it either way).
     */
    override fun late() {
        if (t > 0 && dead < 0 && bloat.hitpoints <= 1 && overkilled(bloat)) die(t - 1)
    }

    private fun die(at: Int) {
        dead = at
        bloat.hitpoints = 0
        bloat.routeDestination.clear()
        bloat.anim(DEATH_SEQ)
        sound(DEATH_SOUND, real(bloat.coords), DEATH_SOUND_RADIUS)
        mes("The Pestilent Bloat is dead.")
    }

    private val handsFalling = HashMap<Int, String>()

    private class Seen(var attackClock: Int, var energy: Int)

    private class Swing(val tick: Int, val spec: Boolean, val holding: String?)

    private val seen = HashMap<Player, Seen>()
    private val pending = HashMap<Player, Swing>()

    /**
     * Everyone's swings as Blert has them (5, on the tick the attack goes off, named as Blert names it): a player's
     * next-attack clock moves on the tick they swing, and a spec takes special energy the same tick. The rooms tick
     * first in a cycle, so what moved since the last look happened on the tick just gone, the room's [t] still. The
     * weapon is the one its first hit carries (a switch straight after the swing doesn't rename it), or the one in hand
     * if no hit lands within [NAME_TICKS].
     */
    private fun recordSwings() {
        for ((p, s) in pending.entries.filter { t - it.value.tick >= NAME_TICKS }) {
            pending.remove(p)
            swing(p, s, s.holding)
        }
        for (p in listOf(owner) + helpers) {
            if (!p.isSlotAssigned || !contains(p.coords)) continue
            val energy = p.vars["varp.sa_energy"]
            val was = seen.getOrPut(p) { Seen(p.actionDelay, energy) }
            if (p.actionDelay != was.attackClock) {
                pending.remove(p)?.let { swing(p, it, it.holding) }
                pending[p] = Swing(t, energy < was.energy, p.righthand?.let { RSCM.getReverseMapping(RSCMType.OBJ, it.id) })
            }
            was.attackClock = p.actionDelay
            was.energy = energy
        }
    }

    private fun swing(p: Player, s: Swing, weapon: String?) {
        recordEvent(ATTACK, "\"player\":{\"name\":\"${p.username}\"},\"attack\":{\"type\":\"${attackName(weapon, s.spec)}\"}", tick = s.tick)
    }

    /** A stall cast (11) by anyone in the room, as Blert names the spell by how long it locks. */
    fun stalled(p: Player, locked: Int) {
        if (!contains(p.coords)) return
        val spell = if (locked == CONTACT_LOCK) "NPC_CONTACT" else "HUMIDIFY"
        recordEvent(SPELL, "\"player\":{\"name\":\"${p.username}\"},\"spell\":{\"type\":\"$spell\"}")
    }

    /** Hands into the room's recording as Blert has them: the drop (112) and the splat (113), with their tiles. */
    private fun recordHands() {
        for ((lands, tiles) in room.falling) {
            if (lands in handsFalling) continue
            val json = "\"bloatHands\":[" + tiles.joinToString(",") { (x, y) -> "{\"x\":${BASE_X + x},\"y\":${BASE_Y + y}}" } + "]"
            handsFalling[lands] = json
            recordEvent(HANDS_DROP, json)
        }
        val landed = handsFalling.keys.filter { it <= room.t }
        for (lands in landed) recordEvent(HANDS_SPLAT, handsFalling.remove(lands)!!)
    }

    override fun autoTarget(): Npc? = bloat

    override val autoStart: CoordGrid
        get() = CoordGrid(3301, 4447, 0)

    override fun barBoss(): Npc? = bloat

    override fun debug(): String = "bloat ${bloat.hitpoints} ${room.mode} down ${room.down} at ${real(bloat.coords)} dead $dead"

    private companion object {
        const val BASE_X = 3280
        const val BASE_Y = 4432
        const val NPC = "npc.tob_bloat"
        const val DEATH_SEQ = "seq.tob_bloat_death"
        const val DEATH_SOUND = "synth.tob_bloat_death"
        const val DEATH_SOUND_RADIUS = 15
        /** His death animation to the room's complete message, the tick he's gone (raid recordings: 21 of 21). */
        const val DEATH_TICKS = 3
        const val ENTRY_HP = 1600
        const val HANDS_DROP = 112
        val HIT_TRACE = System.getenv("TOB_HIT_TRACE") != null
        const val HANDS_SPLAT = 113
        const val ATTACK = 5
        const val SPELL = 11
        const val CONTACT_LOCK = 7
        const val NAME_TICKS = 3
        private val SCYTHES = setOf("obj.scythe_of_vitur", "obj.scythe_of_vitur_bl", "obj.scythe_of_vitur_or")
        private val CLAWS = setOf("obj.dragon_claws")
        private val BGS = setOf("obj.bgs", "obj.bgsg")
        private val HALBERDS = setOf("obj.crystal_halberd", "obj.crystal_halberd_2500")

        fun attackName(weapon: String?, spec: Boolean): String =
            when (weapon) {
                in SCYTHES -> "SCYTHE"
                in CLAWS -> if (spec) "CLAW_SPEC" else "CLAW_SCRATCH"
                in BGS -> if (spec) "BGS_SPEC" else "BGS"
                in HALBERDS -> if (spec) "CHALLY_SPEC" else "CHALLY_SWIPE"
                else -> weapon?.removePrefix("obj.")?.uppercase() ?: "UNARMED"
            }
    }
}
