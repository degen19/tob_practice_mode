package org.rsmod.content.raids.tob.solo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OverkillTest {
    /** A queued hit: the tick it lands on and its damage, in the order they were queued. */
    private data class Queued(val lands: Int, val damage: Int)

    /**
     * Plays [hits] onto a boss with [hitpoints] (floor 1) the way the room does, a tick at a time and each tick's
     * tracker cleared first: the death's tick, the killing hit's when overkilled and the one after when not.
     */
    private fun deathTick(hitpoints: Int, hits: List<Queued>): Int? {
        var left = hitpoints
        val overkill = Overkill<String>()
        for (tick in hits.minOf { it.lands }..hits.maxOf { it.lands }) {
            overkill.clear()
            var killed = false
            val pending = hits.filter { it.lands >= tick }
            for ((i, hit) in pending.withIndex()) {
                if (hit.lands != tick) continue
                val dealt = minOf(hit.damage, left - 1).coerceAtLeast(0)
                val before = left
                overkill.note("boss", before, dealt, 1) { i < pending.lastIndex }
                left -= dealt
                if (before > 1 && left <= 1) killed = true
            }
            if (killed) return if (overkill.has("boss")) tick else tick + 1
        }
        return null
    }

    private fun claws(a: Int, b: Int, c: Int, d: Int) = listOf(Queued(1, a), Queued(1, b), Queued(2, c), Queued(2, d))

    @Test
    fun `claws first hit kills - death with it`() = assertEquals(1, deathTick(21, claws(20, 10, 5, 5)))

    @Test
    fun `claws second hit kills - the second pair is still queued, death with it`() =
        assertEquals(1, deathTick(31, claws(20, 10, 5, 5)))

    @Test
    fun `claws third hit kills - the fourth lands on the emptied bar, death with it`() =
        assertEquals(2, deathTick(36, claws(20, 10, 5, 5)))

    @Test
    fun `claws fourth hit kills - nothing behind it, death a tick on`() =
        assertEquals(3, deathTick(41, claws(20, 10, 5, 5)))

    @Test
    fun `a single hit kills - death a tick on`() = assertEquals(2, deathTick(11, listOf(Queued(1, 10))))

    @Test
    fun `a hit queued before the killing one and still in flight does not count`() =
        assertEquals(2, deathTick(11, listOf(Queued(2, 7), Queued(1, 10))))

    @Test
    fun `a hit queued after the killing one counts even when it lands later`() =
        assertEquals(1, deathTick(11, listOf(Queued(1, 10), Queued(3, 7))))

    @Test
    fun `scythe - a later splat on the emptied bar that tick`() =
        assertEquals(1, deathTick(31, listOf(Queued(1, 30), Queued(1, 15), Queued(1, 7))))

    @Test
    fun `scythe - its last splat kills, death a tick on`() =
        assertEquals(2, deathTick(53, listOf(Queued(1, 30), Queued(1, 15), Queued(1, 7))))

    @Test
    fun `nothing kills`() = assertEquals(null, deathTick(99, claws(20, 10, 5, 5)))
}
