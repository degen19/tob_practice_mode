package org.rsmod.content.raids.tob.solo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VerzikBounceTest {
    private val never = { false }
    private val always = { true }

    @Test
    fun `nobody beside her is never bounced`() {
        assertNull(VerzikBounce.bounced(emptyList<String>(), 3, always) { it.first() })
    }

    @Test
    fun `the whole team beside her is bounced whatever the roll`() {
        assertEquals("a", VerzikBounce.bounced(listOf("a", "b", "c"), 3, never) { it.first() })
        assertEquals("a", VerzikBounce.bounced(listOf("a"), 1, never) { it.first() })
    }

    @Test
    fun `part of the team beside her is bounced only on the roll`() {
        assertNull(VerzikBounce.bounced(listOf("a", "b"), 3, never) { it.first() })
        assertEquals("b", VerzikBounce.bounced(listOf("a", "b"), 3, always) { it.last() })
    }

    @Test
    fun `the one bounced is always one of those beside her and each gets picked`() {
        val random = java.util.Random(7)
        val beside = listOf("a", "b")
        val seen = HashSet<String>()
        var bounces = 0
        repeat(2000) {
            VerzikBounce.bounced(beside, 4, { random.nextDouble() < VerzikBounce.PARTIAL_CHANCE }) { it[random.nextInt(it.size)] }?.let {
                assertTrue(it in beside)
                seen += it
                bounces++
            }
        }
        assertEquals(beside.toSet(), seen)
        assertTrue(bounces in 900..1100)
    }
}
