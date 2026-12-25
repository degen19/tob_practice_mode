package org.rsmod.content.raids.tob.solo

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VerzikEnrageTest {
    @Test
    fun `with no tick set she enrages at a fifth of her health`() {
        assertFalse(enrageDue(400, 0, 701, 3500))
        assertTrue(enrageDue(1, 0, 700, 3500))
    }

    @Test
    fun `a set tick is when, whatever her health`() {
        assertFalse(enrageDue(119, 120, 100, 3500))
        assertTrue(enrageDue(120, 120, 3500, 3500))
    }
}
