package org.rsmod.content.raids.tob.solo

/**
 * Where nylocas stop beside their pillar ([FILE], from Blert's rooms). The game's nylocas spread over two or three
 * tiles at a pillar rather than piling onto one: from the same spawn, the most common tile is only 69% of stops.
 */
object NyloStops {
    private const val FILE = "/tob/nylo_stops.tsv"

    /** A stop tile, room-local, and how often Blert's nylocas stopped there. */
    class Stop(val x: Int, val z: Int, val weight: Int)

    private val WAVE = HashMap<String, MutableList<Stop>>()
    private val SPLIT = HashMap<String, MutableList<Stop>>()

    init {
        val text = checkNotNull(NyloStops::class.java.getResourceAsStream(FILE)) { "missing $FILE" }.bufferedReader().readText()
        for (line in text.lineSequence()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val f = line.split('\t')
            val stop = Stop(f[5].toInt(), f[6].toInt(), f[7].toInt())
            when (f[0]) {
                "stopw" -> WAVE.getOrPut("${f[1]}|${f[2]}|${f[3]}|${f[4]}") { ArrayList() }.add(stop)
                "stops" -> SPLIT.getOrPut("${f[1]}|${f[2]}|${f[3]}") { ArrayList() }.add(stop)
            }
        }
    }

    /** The stops for wave [wave]'s nylocas of [size] from spawn tile [x],[z] at [pillar], or empty. */
    fun forWave(wave: Int, x: Int, z: Int, size: Int, pillar: String): List<Stop> = WAVE["$wave|$x,$z|$size|$pillar"].orEmpty()

    /** The stops for a split of [size] coming to [pillar] from its [side] (N, NE, E, SE, S, SW, W, NW), or empty. */
    fun forSplit(pillar: String, side: String, size: Int): List<Stop> = SPLIT["$pillar|$side|$size"].orEmpty()

    /** One of [stops], by weight, from [roll] in 0 until the total weight. */
    fun pick(stops: List<Stop>, roll: Int): Stop {
        var left = roll
        for (s in stops) {
            if (left < s.weight) return s
            left -= s.weight
        }
        return stops.last()
    }

    fun total(stops: List<Stop>): Int = stops.sumOf { it.weight }
}
