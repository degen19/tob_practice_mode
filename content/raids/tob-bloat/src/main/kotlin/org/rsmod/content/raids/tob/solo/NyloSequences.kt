package org.rsmod.content.raids.tob.solo

/**
 * Blert's sequences (`tob/nylo_sequences.tsv`, from the sim's sequences.json): per party size, seat, wave and attack
 * (counted from 2 ticks before the wave spawns, as Blert does), the share of Blert's fastest rooms in which that attack
 * goes on each target. A target most of them agree on is a trend, which the bots play as Blert's teams do.
 */
object NyloSequences {
    private val SHARES: Map<String, Map<String, Double>> by lazy {
        val text = NyloSequences::class.java.getResourceAsStream(FILE)?.bufferedReader()?.readText() ?: return@lazy emptyMap()
        text.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
            .groupBy({ "${it[0]}|${it[1]}|${it[2]}|${it[3]}" }, { it[4] to it[5].toDouble() })
            .mapValues { (_, v) -> v.toMap() }
    }

    fun share(size: Int, seat: String, wave: Int, attack: Int, label: String): Double = SHARES["$size|$seat|$wave|$attack"]?.get(label) ?: 0.0

    /** The trend for this attack: the target at least [STRONG] of Blert's rooms hit with it, or null. */
    fun trend(size: Int, seat: String, wave: Int, attack: Int): String? =
        SHARES["$size|$seat|$wave|$attack"]?.maxByOrNull { it.value }?.takeIf { it.value >= STRONG }?.key

    /** One of Blert's critical attacks for a seat: its wave, attack number in that wave, target, tick from the wave's spawn, tile and weapon (null: any). */
    class Critical(val wave: Int, val attack: Int, val label: String, val at: Int, val x: Int, val z: Int, val weapon: NyloCrew.Weapon? = null)

    private val CRITICAL: Map<String, List<Critical>> by lazy {
        val text = System.getenv("TOB_NYLO_CRITICAL")?.let { java.io.File(it).readText() }
            ?: NyloSequences::class.java.getResourceAsStream(CRITICAL_FILE)?.bufferedReader()?.readText() ?: return@lazy emptyMap()
        text.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
            .groupBy({ "${it[0]}|${it[1]}" }, { Critical(it[2].toInt(), it[3].toInt(), it[4], it[5].toInt(), it[6].toInt(), it[7].toInt(), it.getOrNull(8)?.takeIf { w -> w.isNotBlank() }?.let { w -> NyloCrew.Weapon.valueOf(w) }) })
    }

    /** Blert's critical attacks for [seat] at party size [size] (`tob/nylo_critical.tsv`), in order. */
    fun critical(size: Int, seat: String): List<Critical> = CRITICAL["$size|$seat"].orEmpty()

    private const val CRITICAL_FILE = "/tob/nylo_critical.tsv"
    private const val FILE = "/tob/nylo_sequences.tsv"
    private const val STRONG = 0.6
}
