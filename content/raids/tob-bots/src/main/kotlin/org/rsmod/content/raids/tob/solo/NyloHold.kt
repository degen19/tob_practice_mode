package org.rsmod.content.raids.tob.solo

/**
 * How long Blert's fastest teams let a wave big live before killing it ([FILE]): below its age there, they almost never
 * kill it, so its splits land after the next wave's check instead of stalling it (wave 18's bigs in trio: killed at 16-19
 * ticks old, where the bots' 8-9 left their splits in the room for wave 19's check).
 */
object NyloHold {
    private const val FILE = "/tob/nylo_hold.tsv"

    private val AGE: Map<String, Int> by lazy {
        val text = System.getenv("TOB_NYLO_HOLD")?.let { java.io.File(it).readText() }
            ?: NyloHold::class.java.getResourceAsStream(FILE)?.bufferedReader()?.readText() ?: return@lazy emptyMap()
        text.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.associate { "${it[0]}|${it[1]}" to it[2].toInt() }
    }

    /** The age Blert's fast teams of [size] wait for before killing big [key], or 0. */
    fun age(size: Int, key: String): Int = AGE["$size|$key"] ?: 0
}
