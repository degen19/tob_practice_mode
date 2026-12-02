package org.rsmod.content.raids.tob.solo

import org.rsmod.api.player.output.mes
import org.rsmod.game.entity.Player

/**
 * game.yml's `gameplay.tob-bots`, off by default: the Theatre's bot paths (room and watch commands, bots filling a
 * party, the bot sims) only work on a world that turns it on.
 */
object TobBotsSwitch {
    @Volatile var enabled: Boolean = false

    /** True (and tells the player) when the bots are off. */
    fun refuse(player: Player): Boolean {
        if (enabled) return false
        player.mes("Not available yet.")
        return true
    }
}
