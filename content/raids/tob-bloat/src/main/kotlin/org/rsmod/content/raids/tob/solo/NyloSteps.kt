package org.rsmod.content.raids.tob.solo

/**
 * The step Blert's nylocas most often take from a floor tile toward the tile they stop on ([FILE]), where it isn't the
 * plain diagonal-then-x-then-z step: bigs walk straight down a pillar's side, nylocas come off the lanes square, and the
 * last step onto a stop tile is often diagonal. Keys and steps are room-local.
 */
object NyloSteps {
    private const val FILE = "/tob/nylo_steps.tsv"

    private val NEXT = HashMap<Long, Int>()

    init {
        val text = checkNotNull(NyloSteps::class.java.getResourceAsStream(FILE)) { "missing $FILE" }.bufferedReader().readText()
        for (line in text.lineSequence()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val f = line.split('\t').map { it.toInt() }
            NEXT[key(f[0], f[1], f[2], f[3], f[4])] = f[5] shl 8 or f[6]
        }
    }

    private fun key(x: Int, z: Int, size: Int, stopX: Int, stopZ: Int): Long =
        (x.toLong() shl 32) or (z.toLong() shl 24) or (size.toLong() shl 16) or (stopX.toLong() shl 8) or stopZ.toLong()

    /** The room-local tile Blert's nylocas of [size] step to from [x],[z] heading for [stopX],[stopZ], or null. */
    fun next(x: Int, z: Int, size: Int, stopX: Int, stopZ: Int): Pair<Int, Int>? =
        NEXT[key(x, z, size, stopX, stopZ)]?.let { (it shr 8) to (it and 0xff) }
}
