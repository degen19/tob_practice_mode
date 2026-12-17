package org.rsmod.content.raids.tob.solo

import java.util.concurrent.ConcurrentHashMap

/** The rooms a procedure is written for (Bloat keeps its own procedure library). */
enum class PlanRoom(val label: String, val room: TobRoom, val botsPlay: Boolean) {
    Maiden("Maiden", TobRoom.MAIDEN, true),
    Nylo("Nylocas", TobRoom.NYLOCAS, true),
    Sote("Sotetseg", TobRoom.SOTETSEG, false),
    Xarpus("Xarpus", TobRoom.XARPUS, true),
    Verzik("Verzik", TobRoom.VERZIK, false),
}

/** One attack in a procedure line: its letter ([PlanSchema.Pick.letter]), the distance it's thrown from (0: any) and its target ("": the boss). */
data class PlanMove(val letter: Char, val dist: Int = 0, val target: String = "") {
    fun code(): String = buildString {
        append(letter)
        if (dist > 0) append(dist)
        if (target.isNotEmpty()) append('(').append(target).append(')')
    }

    companion object {
        private val TOKEN = Regex("([a-z])(\\d*)(?:\\(([^)]*)\\))?")

        fun parseLine(s: String): List<PlanMove> =
            TOKEN.findAll(s).map { m -> PlanMove(m.groupValues[1][0], m.groupValues[2].toIntOrNull() ?: 0, m.groupValues[3]) }.toList()
    }
}

/** A seat's part of a procedure: its settings by key and its attack lines by key. */
data class SeatPlan(val values: Map<String, Int> = emptyMap(), val lines: Map<String, List<PlanMove>> = emptyMap())

/**
 * A team's procedure for one room, seat by seat in the party's seat order, plus settings for the whole team. Stored as
 * one line of text ([encode]): `t;key=value...` then a segment a seat, `s;key=value...;Lkey=moves...`.
 */
data class RoomPlan(val room: PlanRoom, val seats: List<SeatPlan>, val team: Map<String, Int> = emptyMap()) {
    fun encode(): String {
        val head = (listOf("t") + team.map { (k, v) -> "$k=$v" }).joinToString(";")
        val rest =
            seats.map { s ->
                (listOf("s") + s.values.map { (k, v) -> "$k=$v" } + s.lines.map { (k, v) -> "L$k=${v.joinToString("") { it.code() }}" }).joinToString(";")
            }
        return (listOf(head) + rest).joinToString(",")
    }

    fun seat(i: Int): SeatPlan = seats.getOrElse(i) { SeatPlan() }

    fun withSeat(i: Int, seat: SeatPlan): RoomPlan {
        val list = seats.toMutableList()
        while (list.size <= i) list += SeatPlan()
        list[i] = seat
        return copy(seats = list)
    }

    companion object {
        fun decode(room: PlanRoom, text: String): RoomPlan {
            val parts = text.split(',')
            val team = HashMap<String, Int>()
            val seats = ArrayList<SeatPlan>()
            for (part in parts) {
                val fields = part.split(';')
                val values = LinkedHashMap<String, Int>()
                val lines = LinkedHashMap<String, List<PlanMove>>()
                for (f in fields.drop(1)) {
                    val eq = f.indexOf('=')
                    if (eq <= 0) continue
                    val k = f.substring(0, eq)
                    val v = f.substring(eq + 1)
                    if (k.startsWith("L")) lines[k.substring(1)] = PlanMove.parseLine(v) else v.toIntOrNull()?.let { values[k] = it }
                }
                when (fields.firstOrNull()) {
                    "t" -> team.putAll(values)
                    "s" -> seats += SeatPlan(values, lines)
                }
            }
            return RoomPlan(room, seats, team)
        }
    }
}

/**
 * What each room's procedure holds, row by row: settings to cycle through and lines of attacks. Defaults come from
 * the bots' own procedures (the server's), so an untouched row plays as before.
 */
object PlanSchema {
    sealed interface Row {
        val key: String
        val label: String
    }

    /** A setting: one of [options] (an index), or a number from [min] to [max] when [options] is empty. */
    class Setting(override val key: String, override val label: String, val options: List<String>, val min: Int = 0, val max: Int = options.size - 1, val team: Boolean = false) : Row {
        fun show(v: Int): String = options.getOrNull(v) ?: v.toString()
    }

    /** A line of attacks picked from [picks]; [aimed] lines take a target and a distance per attack. */
    class Line(override val key: String, override val label: String, val picks: List<Pick>, val aimed: Boolean = false, val phase: Int = 0, val note: String = "") : Row

    /** An attack: its code letter, its name, how far it reaches (0: melee) and whether it can go at a crab. */
    class Pick(val letter: Char, val name: String, val range: Int = 0, val atCrab: Boolean = false)

    private val TBR = Pick('t', "Tbow", 10, true)
    private val TBA = Pick('a', "Tbow acc", 10, true)
    private val AX = Pick('x', "Ax", 7, true)
    private val RALOS = Pick('r', "Ralos", 7)
    private val ZCB = Pick('z', "Zcb", 8)
    private val BP = Pick('b', "Blowpipe", 5, true)
    private val MAUL = Pick('m', "Maul")
    private val SCYTHE = Pick('s', "Scythe", 0, true)
    private val CLAWS = Pick('c', "Claws")
    private val DINH = Pick('d', "Dinh's")
    private val SURGE = Pick('u', "Surge")
    private val CHIN = Pick('h', "Chin", 9, true)
    private val BGS = Pick('g', "Bgs")
    private val HALBERD = Pick('l', "Chally")

    val MAIDEN_OPENING = listOf(TBR, TBA, AX, RALOS, ZCB, BP, MAUL, SCYTHE, CLAWS, DINH, SURGE, CHIN)
    val MAIDEN_PHASE = listOf(MAUL, RALOS, ZCB, CLAWS, DINH, SURGE, SCYTHE, CHIN, TBR, TBA, BP, AX)
    val BOSS_SPECS = listOf(MAUL, BGS, CLAWS, RALOS, ZCB, HALBERD, DINH)

    /** Crab targets for an aimed attack in a phase ([phase]: 7, 5 or 3); "" is Maiden herself. */
    fun targets(phase: Int): List<String> = listOf("") + CRABS.map { "$phase$it" }

    val CRABS = listOf("n1", "n2", "n3", "n4a", "n4b", "s1", "s2", "s3", "s4a", "s4b")

    fun pick(room: PlanRoom, letter: Char): Pick? = rows(room).filterIsInstance<Line>().flatMap { it.picks }.firstOrNull { it.letter == letter }

    fun targetName(t: String): String = if (t.isEmpty()) "her" else "${t[0]}0s ${t.substring(1).uppercase()}"

    fun rows(room: PlanRoom): List<Row> =
        when (room) {
            PlanRoom.Maiden ->
                listOf(
                    Setting("spec", "Starting spec", listOf("100%", "95%")),
                    Setting("lb", "Lightbearer cycles", emptyList(), 0, 5),
                    Line("open", "Start to the 70s", MAIDEN_OPENING, note = "prefire first"),
                    Line("p70", "70s to 50s", MAIDEN_PHASE, aimed = true, phase = 7),
                    Line("p50", "50s to 30s", MAIDEN_PHASE, aimed = true, phase = 5),
                    Line("p30", "30s to the kill", MAIDEN_PHASE, aimed = true, phase = 3),
                )
            PlanRoom.Nylo ->
                listOf(
                    Setting("tome", "Tome special", listOf("Blert's", "Off")),
                    Setting("dinh", "Dinh's", listOf("Built-in", "Off", "From a wave")),
                    Setting("wave", "Dinh's from wave", emptyList(), 1, 31),
                    Setting("claws", "Claws", listOf("On", "Off")),
                )
            PlanRoom.Sote ->
                listOf(Line("p1", "Opening", BOSS_SPECS), Line("p2", "After maze 1", BOSS_SPECS), Line("p3", "After maze 2", BOSS_SPECS))
            PlanRoom.Xarpus ->
                listOf(
                    Setting("open", "Opening spec", listOf("Maul", "Bgs", "Claws", "None")),
                    Setting("dps", "Spec after", listOf("Claws", "Zcb")),
                    Setting("spec", "Starting spec", listOf("100%", "95%")),
                    Setting("lb", "Lightbearer cycles", emptyList(), 0, 3),
                    Setting("chally", "Chally his last hitpoints", listOf("Off", "On"), team = true),
                )
            PlanRoom.Verzik ->
                listOf(Setting("dawn", "P1 Dawnbringer specs", emptyList(), 0, 6), Line("p2", "P2 specs", BOSS_SPECS), Line("p3", "P3 specs", BOSS_SPECS))
        }

    /** The value a setting has with nothing planned: the server's own procedure for that seat. */
    fun default(room: PlanRoom, key: String, size: Int, seat: Int): Int {
        val xarpus = org.rsmod.content.raids.tob.bloat.xarpus.XarpusPlan.BY_SCALE[size.coerceIn(1, 5)]
        val xp = xarpus?.players?.getOrNull(seat % xarpus.players.size)
        return when (room to key) {
            PlanRoom.Nylo to "wave" -> 20
            PlanRoom.Xarpus to "open" -> when (xp?.open) { "maul" -> 0; "bgs" -> 1; "none" -> 3; else -> 2 }
            PlanRoom.Xarpus to "dps" -> if (xp?.dps == "zcb") 1 else 0
            PlanRoom.Xarpus to "spec" -> if (xp?.startSpec == 95) 1 else 0
            PlanRoom.Xarpus to "lb" -> xp?.lbCycles ?: 0
            PlanRoom.Xarpus to "chally" -> if (xarpus?.chally == true) 1 else 0
            PlanRoom.Verzik to "dawn" -> if (seat == 0) 3 else 0
            else -> 0
        }
    }

    fun value(plan: RoomPlan, row: Setting, size: Int, seat: Int): Int =
        (if (row.team) plan.team[row.key] else plan.seat(seat).values[row.key]) ?: default(plan.room, row.key, size, seat)
}

/**
 * The procedure each party's bots play, room by room, by leader: set from Build Procedure and Saved Procedures in
 * the lobby, read by the bots as a room starts. A room with none plays the server's own.
 */
object TobPlans {
    private val active = ConcurrentHashMap<String, MutableMap<PlanRoom, RoomPlan>>()

    /** Which saved plan each room's came from (0: edited or the server's), by leader, for the screens. */
    private val loaded = ConcurrentHashMap<String, MutableMap<PlanRoom, Int>>()

    fun plan(leader: String, room: PlanRoom): RoomPlan? = active[leader.lowercase()]?.get(room)

    fun set(leader: String, room: PlanRoom, plan: RoomPlan?, from: Int = 0) {
        val key = leader.lowercase()
        if (plan == null) active[key]?.remove(room) else active.getOrPut(key) { ConcurrentHashMap() }[room] = plan
        loaded.getOrPut(key) { ConcurrentHashMap() }[room] = from
    }

    fun loadedFrom(leader: String, room: PlanRoom): Int = loaded[leader.lowercase()]?.get(room) ?: 0
}
