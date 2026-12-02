package org.rsmod.content.raids.tob.solo

/**
 * How often Blert's fast teams leave a wave nylo to run out instead of killing it ([FILE]), by the room it came into:
 * the live count at its wave's spawn and, late in the room, whether there has been a stall yet. Teams call these in
 * the moment (dimming), so a bot rolls against the share for the room it is in rather than always or never leaving it.
 */
object NyloLeave {
    private const val FILE = "/tob/nylo_leave.tsv"

    private val SHARE: Map<String, Int> by lazy {
        val text = System.getenv("TOB_NYLO_LEAVE")?.let { java.io.File(it).readText() }
            ?: NyloLeave::class.java.getResourceAsStream(FILE)?.bufferedReader()?.readText() ?: return@lazy emptyMap()
        text.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
            .associate { "${it[0]}|${it[1]}|${it[2]}|${it[3]}" to it[4].toInt() }
    }

    private fun aliveBucket(alive: Int): Int = if (alive <= 12) 0 else if (alive <= 14) 1 else 2

    /** The percent of Blert's fast rooms of [size] that left nylo [key] in a room like this one, or 0. */
    fun share(size: Int, key: String, wave: Int, aliveAtSpawn: Int, stalls: Int): Int {
        val stall = if (wave >= STALL_FROM) (if (stalls > 0) 1 else 0) else -1
        return SHARE["$size|$key|${aliveBucket(aliveAtSpawn)}|$stall"] ?: 0
    }

    private const val STALL_FROM = 26
}
