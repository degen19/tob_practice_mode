package org.rsmod.content.raids.tob

import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.game.entity.Player

/**
 * Stunned where they stand for [ticks]: they can't move, but nothing else waits on it - hits, eating and switches all go
 * on as normal (Verzik's bounce, Bloat's falling flesh; the owner).
 */
fun Player.stunInPlace(ticks: Int) {
    frozen = true
    routeDestination.clear()
    clearInteractionRoute()
    timer("timer.combat_freeze", ticks)
}
