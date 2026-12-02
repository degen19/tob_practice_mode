package org.rsmod.content.raids.tob.solo

import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.util.Wearpos
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.content.raids.tob.bloat.RaidBots
import org.rsmod.game.MapClock
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.map.CoordGrid

/**
 * A Blert Nylocas room, as the dev replay mode plays it back (`TOB_NYLO_REPLAY=<script.tsv>`, written by
 * work/replay/extract.py): the party, every player's tile each tick, their attacks (tick, Blert attack, weapon, the
 * server's key for the nylo), each nylo's hitpoints as Blert saw them, split colours, and the drops no attack explains
 * (thralls, vengeance). Ticks are Blert's; [NyloSolo.wave1At] lines the room's up with them at wave 1.
 */
class NyloReplayScript private constructor(
    val source: String,
    val wave1: Int,
    val boss: Int,
    val players: List<Pair<String, String>>,
    private val pos: List<Map<Int, Pair<Int, Int>>>,
    val attacks: List<Attack>,
    private val hp: Map<String, List<IntArray>>,
    val splits: Map<String, Char>,
    val ambient: Map<Int, List<Pair<String, Int>>>,
    private val chases: Map<String, Int>,
    val pillars: Map<String, String>,
    private val stops: Map<String, Pair<Int, Int>>,
) {
    class Attack(val tick: Int, val player: Int, val proto: Int, val weapon: Int, val key: String, val name: String, val category: String, val damage: Int, val land: Int, val splash: Map<String, Int>) {
        var landed = false
        val splashed = HashSet<String>()
    }

    /** The replay's bots, in Blert's party order. */
    val seats = ArrayList<org.rsmod.game.entity.Player>()

    /** The bot an aggressive nylo goes after: the one whose player it stayed closest to in Blert's room. */
    fun chases(key: String): org.rsmod.game.entity.Player? = chases[key]?.let { seats.getOrNull(it) }

    /** Each bot's last few clicked attacks, for the room to credit their hits with Blert's damage. */
    val clicked = HashMap<org.rsmod.game.entity.Player, ArrayDeque<Attack>>()

    /**
     * The damage a hit from [player] on the nylo [key] does: the Blert damage of the first of its recent attacks that
     * hasn't landed on that nylo yet (as its target, or splashed by it); 0 for a hit no Blert attack explains.
     */
    fun damageFor(player: org.rsmod.game.entity.Player?, key: String): Int {
        val recent = clicked[player ?: return 0] ?: return 0
        recent.firstOrNull { it.key == key && !it.landed }?.let { it.landed = true; return it.damage }
        recent.firstOrNull { key in it.splash && key !in it.splashed }?.let { it.splashed += key; return it.splash.getValue(key) }
        return 0
    }

    /** Where [player] stood on [tick], room-local, or null when Blert doesn't know. */
    fun posAt(player: Int, tick: Int): Pair<Int, Int>? = pos.getOrNull(player)?.get(tick)

    /** Where a nylo stopped beside its pillar in Blert's room (room-local), or null. */
    fun stopAt(key: String): Pair<Int, Int>? = stops[key]

    /** The tick a big's splits came out in Blert's room, or null. */
    fun splitAt(key: String): Int? = hp["$key:0"]?.firstOrNull()?.get(0)

    /** A nylo's hitpoints on [tick] as Blert saw them (its last change at or before it), or null before it was seen. */
    fun hpAt(key: String, tick: Int): Int? = hp[key]?.lastOrNull { it[0] <= tick }?.get(1)

    companion object {
        /** The script the room plays back, when the dev replay mode is on. */
        val ACTIVE: NyloReplayScript? by lazy { System.getenv("TOB_NYLO_REPLAY")?.let { parse(java.io.File(it).readText()) } }

        fun parse(text: String): NyloReplayScript {
            val meta = HashMap<String, String>()
            val players = ArrayList<Pair<String, String>>()
            val pos = ArrayList<HashMap<Int, Pair<Int, Int>>>()
            val attacks = ArrayList<Attack>()
            val hp = HashMap<String, MutableList<IntArray>>()
            val splits = HashMap<String, Char>()
            val ambient = HashMap<Int, MutableList<Pair<String, Int>>>()
            val chases = HashMap<String, Int>()
            val pillars = HashMap<String, String>()
            val stops = HashMap<String, Pair<Int, Int>>()
            for (line in text.lineSequence()) {
                if (line.isBlank()) continue
                val f = line.split('\t')
                when (f[0]) {
                    "meta" -> meta[f[1]] = f[2]
                    "player" -> players.add(f[2] to f[3])
                    "pos" -> {
                        val i = f[1].toInt()
                        while (pos.size <= i) pos.add(HashMap())
                        pos[i][f[2].toInt()] = f[3].toInt() to f[4].toInt()
                    }
                    "atk" -> attacks.add(
                        Attack(
                            f[1].toInt(), f[2].toInt(), f[3].toInt(), f[4].toIntOrNull() ?: -1, f[5], f[6], f[7], f[8].toInt(), f[9].toInt(),
                            f.getOrNull(10).orEmpty().split(';').filter { it.contains('=') }.associate { it.substringBefore('=') to it.substringAfter('=').toInt() },
                        ),
                    )
                    "hp" -> hp.getOrPut(f[1]) { ArrayList() }.add(intArrayOf(f[2].toInt(), f[3].toInt()))
                    "split" -> splits[f[1]] = f[2][0]
                    "amb" -> ambient.getOrPut(f[2].toInt()) { ArrayList() }.add(f[1] to f[3].toInt())
                    "aggro" -> chases[f[1]] = f[2].toInt()
                    "pillar" -> pillars[f[1]] = f[2]
                    "stop" -> stops[f[1]] = f[2].toInt() to f[3].toInt()
                }
            }
            return NyloReplayScript(
                meta["source"] ?: "?", meta["wave1"]?.toIntOrNull() ?: 4, meta["boss"]?.toIntOrNull() ?: -1,
                players, pos, attacks, hp, splits, ambient, chases, pillars, stops,
            )
        }
    }
}

/**
 * The dev replay mode's crew: each bot is one of the Blert room's players, standing where they stood and swinging what
 * they swung at the same nylo on the same tick. It decides nothing; whatever the server does differently with the same
 * clicks shows up in its trace (`nyloreplay` lines: each planned attack, each real swing, each tile it was off by).
 */
class NyloReplay(
    override val room: NyloSolo,
    private val members: List<Pair<Player, NyloRole>>,
    private val bots: RaidBots,
    private val clock: MapClock,
    private val barrage: Int,
    private val script: NyloReplayScript,
) : BotCrew {
    private val byTick: Map<Int, List<NyloReplayScript.Attack>> = script.attacks.groupBy { it.tick }
    private val lastDelay = HashMap<Player, Int>()
    private val aimed = HashMap<Player, String>()
    private val waiting = HashMap<Player, MutableList<NyloReplayScript.Attack>>()
    private val clickedAt = HashMap<Player, Int>()
    private val pendingClick = HashMap<Player, Triple<NyloReplayScript.Attack, Int, Npc>>()
    private var prepared = false
    private var done = -1
    private var issued = 0
    private var swung = 0

    override fun starts(): List<CoordGrid> =
        members.indices.map { i -> (0..START_LOOK).firstNotNullOfOrNull { t -> script.posAt(i, t)?.takeIf { it.second <= ARENA_TOP } }?.let { (x, z) -> tile(x, z) } ?: room.entry }

    override fun doneAt(): Int = done

    override fun summary(): String = "replay ${script.source}: ${room.bossTick.takeIf { it >= 0 }?.let { "boss t$it (Blert t${script.boss})" } ?: "no boss"}, $issued attacks issued, $swung swings"

    override fun tick() {
        if (!prepared) {
            prepared = true
            script.seats.clear()
            script.seats.addAll(members.map { it.first })
            for ((i, m) in members.withIndex()) fit(m.first, i)
        }
        if (room.bossTick >= 0 && done < 0) {
            done = room.t
            println("nyloreplay ${script.source} end room t${room.t} boss t${room.bossTick} blert t${script.boss} offset ${(room.wave1At - script.wave1)}")
        }
        if (done >= 0 || room.t < 0) return
        val b = room.t - (room.wave1At - script.wave1)
        val now = clock.cycle
        for ((i, m) in members.withIndex()) {
            val bot = m.first
            if (!bot.isSlotAssigned) continue
            if (bot.actionDelay != lastDelay[bot]) {
                lastDelay[bot] = bot.actionDelay
                if (bot.actionDelay > now) {
                    swung++
                    pendingClick -= bot
                    bot.clearInteraction()
                    println("nyloreplay ${script.source} swing b${b - 1} p$i ${aimed[bot]}")
                }
            }
            script.posAt(i, b - 1)?.let { (x, z) ->
                val me = room.real(bot.coords)
                val off = maxOf(kotlin.math.abs(me.x - ROOM_X - x), kotlin.math.abs(me.z - ROOM_Z - z))
                if (off > 1) println("nyloreplay ${script.source} drift b$b p$i off $off me ${me.x - ROOM_X},${me.z - ROOM_Z} blert $x,$z route ${bot.routeDestination.isNotEmpty()} clicked ${clickedAt[bot]}")
            }
            pendingClick[bot]?.let { (a, at, npc) ->
                if (b - at >= NO_SWING) {
                    pendingClick -= bot
                    val me = room.real(bot.coords)
                    val them = room.real(npc.coords)
                    val size = npc.visType.size
                    val d = maxOf(maxOf(them.x - me.x, me.x - (them.x + size - 1)).coerceAtLeast(0), maxOf(them.z - me.z, me.z - (them.z + size - 1)).coerceAtLeast(0))
                    println("nyloreplay ${script.source} noswing b${a.tick} p$i ${a.name} ${a.key} dist $d sees ${bots.sees(room.real(bot.coords), them, size)} hp ${npc.hitpoints} me ${me.x - ROOM_X},${me.z - ROOM_Z} it ${them.x - ROOM_X},${them.z - ROOM_Z}")
                }
            }
                        byTick[b + LEAD].orEmpty().filter { it.player == i }.forEach { waiting.getOrPut(bot) { ArrayList() }.add(it) }
            val queue = waiting[bot].orEmpty()
            val ready = queue.firstOrNull { room.byKey(it.key) != null }
            queue.filter { b + LEAD - it.tick > RETRY }.forEach { println("nyloreplay ${script.source} lost b${it.tick} p$i ${it.name} ${it.key}") }
            waiting[bot]?.removeAll { it === ready || b + LEAD - it.tick > RETRY }
            if (ready != null) {
                attack(bot, i, ready, b)
                clickedAt[bot] = b
            } else {
                move(bot, i, b)
            }
        }
    }

    /** Blert's tile for a player is where they stand once a tick is over; a walk clicked now is taken this tick. */
    private fun move(bot: Player, i: Int, b: Int) {
        val there = script.posAt(i, b) ?: return
        val dest = tile(there.first, there.second)
        if (room.real(bot.coords) != dest) bots.walk(bot, room.at(dest))
    }

    private fun attack(bot: Player, i: Int, a: NyloReplayScript.Attack, b: Int) {
        val npc = room.byKey(a.key)
        val here = room.real(bot.coords)
        val want = script.posAt(i, a.tick)
        val off = want?.let { (x, z) -> maxOf(kotlin.math.abs(here.x - ROOM_X - x), kotlin.math.abs(here.z - ROOM_Z - z)) } ?: -1
        println("nyloreplay ${script.source} plan b${a.tick} p$i ${a.name} ${a.key} ${if (npc == null) "gone" else "hp ${npc.hitpoints}"} off $off")
        if (npc == null) return
        val set = gear(a, script.players[i].second)
        for ((slot, obj) in set.worn) {
            val id = obj.asRSCM(RSCMType.OBJ)
            if (bot.worn[slot.slot]?.id != id) bots.equip(bot, slot.slot, id)
        }
        stance(a.name)?.let { VarPlayerIntMapSetter.set(bot, "varp.com_mode", it) }
        if (a.name.endsWith("_SPEC")) {
            VarPlayerIntMapSetter.set(bot, "varp.sa_energy", 1000)
            VarPlayerIntMapSetter.set(bot, "varp.sa_attack", 1)
        }
        aimed[bot] = "${a.name} ${a.key}"
        pendingClick[bot] = Triple(a, b, npc)
        script.clicked.getOrPut(bot) { ArrayDeque() }.apply { addLast(a); while (size > KEPT) removeFirst() }
        issued++
        if (barrages(a.name)) bots.cast(bot, npc, barrage) else bots.attack(bot, npc)
        if (DEBUG) println("nyloreplay ${script.source} click b$b p$i worn ${bot.worn[Wearpos.RightHand.slot]?.id} want ${set.worn.firstOrNull { it.first == Wearpos.RightHand }?.second} inv ${(0 until bot.inv.size).count { bot.inv[it] != null }} delay ${bot.actionDelay - clock.cycle} target ${(bot.interaction as? org.rsmod.game.interact.InteractionNpc)?.target === npc}")
    }

    /** What the bot carries: every set its player's attacks need, the barrage's runes, the Ancients when it barrages. */
    private fun fit(bot: Player, i: Int) {
        val mine = script.attacks.filter { it.player == i }
        val sets = mine.map { gear(it, script.players[i].second) }.distinct()
        val objs = sets.flatMap { s -> s.worn.map { it.second } }.distinct().filter { name -> bot.worn.none { it?.id == name.asRSCM(RSCMType.OBJ) } }
        for (slot in 0 until bot.inv.size) bot.inv[slot] = null
        var slot = 0
        for (obj in objs) if (slot < bot.inv.size) bot.inv[slot++] = org.rsmod.game.inv.InvObj(obj, if (obj == NyloLoadout.CHINCHOMPAS) 1000 else 1)
        if (mine.any { barrages(it.name) }) {
            for (rune in NyloLoadout.BARRAGE_RUNES) if (slot < bot.inv.size) bot.inv[slot++] = org.rsmod.game.inv.InvObj(rune, 100000)
            VarPlayerIntMapSetter.set(bot, "varbit.spellbook", ANCIENTS)
        }
        org.rsmod.content.raids.tob.bloat.fillCharges(bot.inv)
        org.rsmod.content.raids.tob.bloat.fillCharges(bot.worn)
        VarPlayerIntMapSetter.set(bot, "varbit.autocast_set", 0)
        VarPlayerIntMapSetter.set(bot, "varbit.autocast_spell", 0)
        println("nyloreplay ${script.source} fit p$i ${script.players[i].first} ${script.players[i].second} ${objs.size} items${if (slot >= bot.inv.size) " (pack full)" else ""}")
    }

    private fun gear(a: NyloReplayScript.Attack, style: String): GearSet =
        when {
            barrages(a.name) -> NyloLoadout.BARRAGE
            a.name.startsWith("ZORYAS_TOME") || a.name == "SHADOW" || a.name.startsWith("SANG") -> NyloLoadout.TOME
            a.name.startsWith("EYE_OF_AYAK") || a.name == "GLACIAL_TEMOTLI" -> NyloLoadout.ayak(if (style == "MAGIC") 'G' else if (style == "RANGED") 'R' else 'M')
            a.name.startsWith("TWISTED_BOW") -> NyloLoadout.TBOW
            a.name.startsWith("BLOWPIPE") || a.name == "DART" || a.name.startsWith("ROSEWOOD") -> NyloLoadout.BLOWPIPE
            a.name.startsWith("CHIN") -> NyloLoadout.CHINS
            a.name.startsWith("ASCENSION") || a.name.startsWith("VENATOR") -> NyloLoadout.CROSSBOWS
            a.name.startsWith("ZCB") -> NyloLoadout.ZCB
            a.name.startsWith("SCYTHE") -> NyloLoadout.SCYTHE
            a.name.startsWith("CLAW") -> NyloLoadout.CLAWS
            a.name.startsWith("DINHS") -> NyloLoadout.DINH
            a.name.startsWith("SULPHUR") || a.name == "DUAL_MACUAHUITL" -> NyloLoadout.BLADES
            a.name.startsWith("BGS") -> NyloLoadout.BGS
            a.name.startsWith("CHALLY") || a.name.startsWith("NOXIOUS") -> NyloLoadout.HALBERD
            else -> NyloLoadout.OBLIGATOR
        }

    /** The attack style each weapon swings on, as the Nylocas crew sets it (NyloCrew.Weapon's stances). */
    private fun stance(name: String): Int? =
        when {
            name.endsWith("_BARRAGE") -> null
            name == "OBLIGATOR_SMASH" -> 2
            name == "OBLIGATOR_THRUST" || name.startsWith("DINHS") -> 0
            name.startsWith("EYE_OF_AYAK") -> System.getenv("TOB_NYLO_REPLAY_AYAK_STANCE")?.toIntOrNull() ?: 3
            name.startsWith("ZORYAS_TOME") || name == "SHADOW" || name.startsWith("SANG") || name == "GLACIAL_TEMOTLI" -> 3
            else -> 1
        }

    private fun barrages(name: String): Boolean = name.endsWith("_BARRAGE")

    private fun tile(x: Int, z: Int): CoordGrid = CoordGrid(ROOM_X + x, ROOM_Z + z, 0)

    private companion object {
        const val ROOM_X = 3264
        const val ROOM_Z = 4224
        const val ANCIENTS = 1

        /** Blert's players start outside the barrier; a bot starts on its player's first tile inside (room-local z). */
        const val ARENA_TOP = 30
        const val START_LOOK = 20

        /** Clicks go this many ticks before Blert's attack tick: none, as the crew ticks before players are processed. */
        val LEAD = System.getenv("TOB_NYLO_REPLAY_LEAD")?.toIntOrNull() ?: 0

        /** An attack whose nylo isn't there yet (not spawned, or not split out) is tried for this many ticks more. */
        const val RETRY = 2

        /** Clicked attacks kept per bot for their hits to land against (a blowpipe has two or three in the air). */
        const val KEPT = 4

        /** A click that hasn't swung this many ticks on is reported, with why it might not have. */
        const val NO_SWING = 2
        val DEBUG = System.getenv("TOB_NYLO_REPLAY_DEBUG") != null
    }
}
