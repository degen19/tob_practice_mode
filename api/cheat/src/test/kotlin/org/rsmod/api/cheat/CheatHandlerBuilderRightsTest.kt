package org.rsmod.api.cheat

import dev.or2.central.account.Rights
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.rsmod.game.cheat.Cheat
import org.rsmod.game.entity.Player

class CheatHandlerBuilderRightsTest {
    private fun runs(player: Player, setup: CheatHandlerBuilder.() -> Unit): Boolean {
        var ran = false
        val handler =
            CheatHandlerBuilder("test").apply {
                desc = "test"
                setup()
                cheat { ran = true }
            }.build()
        handler.action(Cheat(player, "test", emptyList()))
        return ran
    }

    @Test
    fun `commands are administrators only by default`() {
        assertEquals(false, runs(Player()) {})
        assertEquals(true, runs(Player().apply { modLevel = Rights.ADMINISTRATOR }) {})
    }

    @Test
    fun `a command opted in for players runs for anyone`() {
        assertEquals(true, runs(Player()) { requiredRights = null })
    }
}
