package org.rsmod.content.raids.tob.solo

import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.map.CoordGrid

/**
 * What a raid bot clicks, as it clicks it (the bots' click layer reports each one), so a spectator watching that bot
 * can be shown the click: where it lands and what it does.
 */
object BotClickFeed {
    sealed interface Click {
        val label: String
    }

    /** A button: [component] packed, [slot] its subcomponent (-1 for none). */
    data class Button(val component: Int, val slot: Int, override val label: String) : Click

    data class OnNpc(val npc: Npc, override val label: String) : Click

    data class OnPlayer(val target: Player, override val label: String) : Click

    data class OnTile(val tile: CoordGrid, override val label: String) : Click

    /** Set by [SpectatorPov]. */
    var listener: ((Player, Click) -> Unit)? = null

    fun emit(bot: Player, click: Click) {
        listener?.invoke(bot, click)
    }
}
