package org.rsmod.content.raids.tob.solo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MaidenFreezeBotTest {
    private val spots = MaidenSolo.SPOT_NAMES

    /** Every set a four gets: eight of the ten spots. */
    private fun sets(): List<Set<String>> =
        spots.indices.flatMap { a -> (a + 1 until spots.size).map { b -> spots.filterIndexed { i, _ -> i != a && i != b }.toSet() } }

    private fun botSide(melee: Boolean) = if (melee) MaidenSolo.BOT_FREEZES_FOR_N1_S2 else MaidenSolo.BOT_FREEZES_FOR_S1_N2

    @Test
    fun `the melee freeze's full set is the four's bots' ticks`() {
        val plan = MaidenSolo.botPlan(melee = true, wave = 1, here = spots.toSet() - setOf("N1", "S2"))
        assertEquals(listOf(1, 6, 11, 16), plan.map { it.at })
        assertEquals(listOf(listOf("S1"), listOf("N2"), MaidenSolo.THREES, MaidenSolo.FOURS), plan.map { it.spots })
    }

    @Test
    fun `the mage's full set is the four's bots' ticks`() {
        for (wave in 1..3) {
            val plan = MaidenSolo.botPlan(melee = false, wave = wave, here = spots.toSet() - setOf("N3", "S3"))
            assertEquals(listOf(2, 7), plan.map { it.at })
            assertEquals(listOf(listOf("N1"), listOf("S2")), plan.map { it.spots })
        }
    }

    @Test
    fun `a missing first crab keeps its slot or frees it as the bots do`() {
        val noS1 = spots.toSet() - setOf("S1", "N1")
        assertEquals(listOf(6, 11, 16), MaidenSolo.botPlan(true, 1, noS1).map { it.at })
        assertEquals(listOf(6, 11, 16), MaidenSolo.botPlan(true, 2, noS1).map { it.at })
        assertEquals(listOf(1, 11, 16), MaidenSolo.botPlan(true, 3, noS1).map { it.at })
    }

    @Test
    fun `with no N1 the mage ice rushes the S2 two ticks after the set`() {
        val noN1 = spots.toSet() - setOf("S1", "N1")
        for (wave in 1..3) {
            val plan = MaidenSolo.botPlan(false, wave, noN1)
            assertEquals(listOf(2), plan.map { it.at })
            assertEquals(listOf(listOf("S2")), plan.map { it.spots })
            assertTrue(plan.single().rush)
        }
        assertTrue(MaidenSolo.botPlan(false, 1, spots.toSet() - setOf("N3", "S3")).none { it.rush })
        assertTrue(sets().all { here -> (1..3).all { w -> MaidenSolo.botPlan(true, w, here).none { it.rush } } })
    }

    @Test
    fun `every set's barrages are a cooldown apart and cover every bot crab once`() {
        for (melee in listOf(true, false)) for (wave in 1..3) for (here in sets()) {
            val plan = MaidenSolo.botPlan(melee, wave, here)
            val what = "melee=$melee wave=$wave here=$here"
            assertTrue(plan.zipWithNext().all { (a, b) -> b.at - a.at >= MaidenSolo.BARRAGE_SPEED }, what)
            assertTrue(plan.isEmpty() || plan.first().at >= 1, what)
            val mine = here.filter { it in botSide(melee) }
            assertEquals(mine.sorted(), plan.flatMap { it.spots }.filter { it in here }.sorted(), what)
            assertTrue(plan.all { c -> c.spots.any { it in here } }, what)
        }
    }
}
