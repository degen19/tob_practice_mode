package org.rsmod.content.raids.tob.solo

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper

/**
 * Every clean Blert room of a team size (`tools/bloat-sim/blert_library.py`): Bloat's south-west tile each tick, the
 * down ticks, and each player's tile, attacks and stall casts each tick. When Bloat leaves the room the bots are
 * copying, they pick up another one where he stands the same, turned or mirrored to fit.
 */
class BloatLibrary(val rooms: List<Room>) {
    class Room(val source: String, val bloat: Map<Int, Pair<Int, Int>>, val downs: List<Int>, val players: List<Player>) {
        fun downAt(t: Int): Int? = downs.lastOrNull { it <= t && t - it < DOWN_TICKS }

        fun walk(t: Int): Int = downs.count { it + DOWN_TICKS <= t } + 1
    }

    class Player(val name: String, val stall: Boolean, val track: Map<Int, Pair<Int, Int>>, val acts: Map<Int, String>, val casts: Set<Int>)

    /** One of the room's eight symmetries, on tiles: Bloat's south-west tile maps through his centre. */
    enum class Turn {
        NONE, ROT90, ROT180, ROT270, FLIP_Y, FLIP_X, DIAG, ANTI;

        fun tile(c: Pair<Int, Int>): Pair<Int, Int> {
            val (x, y) = c
            return when (this) {
                NONE -> x to y
                ROT90 -> EDGE - y to x
                ROT180 -> EDGE - x to EDGE - y
                ROT270 -> y to EDGE - x
                FLIP_Y -> x to EDGE - y
                FLIP_X -> EDGE - x to y
                DIAG -> y to x
                ANTI -> EDGE - y to EDGE - x
            }
        }

        fun sw(c: Pair<Int, Int>): Pair<Int, Int> = tile((c.first + 2) to (c.second + 2)).let { (it.first - 2) to (it.second - 2) }
    }

    companion object {
        private const val EDGE = 31
        private const val DOWN_TICKS = 33
        private val MAPPER = ObjectMapper()
        private val CACHE = HashMap<Int, BloatLibrary>()

        fun forTeam(size: Int): BloatLibrary =
            synchronized(CACHE) {
                CACHE.getOrPut(size.coerceIn(1, 5)) {
                    val stream = BloatLibrary::class.java.getResourceAsStream("/tob/bloat/library_${size.coerceIn(1, 5)}.json")
                    if (stream == null) BloatLibrary(emptyList()) else parse(stream.bufferedReader().readText())
                }
            }

        /** The roles of a saved Bloat procedure ([BloatProcedures]) for [size], as library rooms by role name. */
    fun procedure(size: Int, name: String): Map<String, Room>? =
        BloatProcedures.roles(size, name)?.mapValues { (_, room) -> parse("{\"rooms\":[$room]}").rooms.single() }

    fun parse(text: String): BloatLibrary =
            BloatLibrary(
                MAPPER.readTree(text).path("rooms").map { r ->
                    Room(
                        r.path("source").asText(),
                        tiles(r.path("bloat")),
                        r.path("downs").map { it.asInt() },
                        r.path("players").map { p ->
                            Player(
                                p.path("name").asText(),
                                p.path("stall").asBoolean(),
                                tiles(p.path("track")),
                                p.path("acts").fields().asSequence().associate { (k, v) -> k.toInt() to v.asText() },
                                p.path("casts").map { it.asInt() }.toSet(),
                            )
                        },
                    )
                },
            )

        private fun tiles(node: JsonNode): Map<Int, Pair<Int, Int>> =
            node.fields().asSequence().associate { (k, v) -> k.toInt() to (v[0].asInt() to v[1].asInt()) }
    }
}
