package org.rsmod.api.account

import java.time.LocalDateTime
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.rsmod.api.account.character.OnlineSession

class OnlineSessionTest {
    private val now = LocalDateTime.of(2026, 12, 22, 17, 0)

    @Test
    fun `a character online on another world is held`() {
        assertTrue(OnlineSession.heldElsewhere(UK, now.minusSeconds(30), US, now))
        assertTrue(OnlineSession.heldElsewhere(UK, now.minusSeconds(OnlineSession.STALE_SECONDS), US, now))
    }

    @Test
    fun `not by this world, a world that let go, or one that stopped refreshing`() {
        assertFalse(OnlineSession.heldElsewhere(US, now, US, now))
        assertFalse(OnlineSession.heldElsewhere(null, null, US, now))
        assertFalse(OnlineSession.heldElsewhere(UK, now.minusSeconds(OnlineSession.STALE_SECONDS + 1), US, now))
    }

    private companion object {
        const val UK = 255
        const val US = 256
    }
}
