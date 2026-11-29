package org.rsmod.content.raids.tob.lobby

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SetupBitsTest {
    @Test
    fun `fields round-trip without touching their neighbours`() {
        var packed = 0
        for (slot in 0 until 5) packed = SetupBits.set(packed, slot * 3, 3, slot + 1)
        assertEquals(listOf(1, 2, 3, 4, 5), (0 until 5).map { SetupBits.get(packed, it * 3, 3) })
        packed = SetupBits.set(packed, 6, 3, 0)
        assertEquals(listOf(1, 2, 0, 4, 5), (0 until 5).map { SetupBits.get(packed, it * 3, 3) })
    }

    @Test
    fun `a value too big for its field is cut to the field`() {
        val packed = SetupBits.set(-1, 4, 2, 7)
        assertEquals(3, SetupBits.get(packed, 4, 2))
        assertEquals(-1, packed)
    }

    @Test
    fun `the top bit of a varp works`() {
        val packed = SetupBits.set(0, 31, 1, 1)
        assertEquals(1, SetupBits.get(packed, 31, 1))
        assertEquals(Int.MIN_VALUE, packed)
    }
}
