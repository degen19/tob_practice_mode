package org.rsmod.content.raids.tob.solo

/**
 * How often Blert's fast teams leave a wave nylo to run out instead of killing it ([FILE]), by the room it came into:
 * the live count at its wave's spawn and, late in the room, whether there has been a stall yet. Teams call these in
 * the moment (dimming), so a bot rolls against the share for the room it is in rather than always or never leaving it.
 */
object NyloLeave {
    private const val FILE = "/tob/nylo_leave.tsv"

    private val SHARE: Map<String, Int> by lazy {
        rows().filter { it[0] != "cut" }.associate { "${it[0]}|${it[1]}|${it[2]}|${it[3]}" to it[4].toInt() }
    }

    /** Per size and wave, the bots' live counts that match Blert's buckets: our rooms run emptier than Blert's. */
    private val CUTS: Map<String, Pair<Int, Int>> by lazy { rows().filter { it[0] == "cut" }.associate { "${it[1]}|${it[2]}" to (it[3].toInt() to it[4].toInt()) } }

    private fun rows(): List<List<String>> {
        val text = System.getenv("TOB_NYLO_LEAVE")?.let { java.io.File(it).readText() }
            ?: NyloLeave::class.java.getResourceAsStream(FILE)?.bufferedReader()?.readText() ?: return emptyList()
        return text.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.toList()
    }

    private fun aliveBucket(size: Int, wave: Int, alive: Int): Int {
        val (low, high) = CUTS["$size|$wave"] ?: (12 to 15)
        return if (alive <= low) 0 else if (alive >= high) 2 else 1
    }

    /** The percent of Blert's fast rooms of [size] that left nylo [key] in a room like this one, or 0. */
    fun share(size: Int, key: String, wave: Int, aliveAtSpawn: Int, stalls: Int): Int {
        val stall = if (wave >= STALL_FROM) (if (stalls > 0) 1 else 0) else -1
        return SHARE["$size|$key|${aliveBucket(size, wave, aliveAtSpawn)}|$stall"] ?: 0
    }

    private const val STALL_FROM = 26
}
