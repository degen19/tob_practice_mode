package org.rsmod.content.raids.tob

import java.util.WeakHashMap
import org.rsmod.game.entity.Player

/** Verzik's green ball hits, by the cycle they land on: they're queued, but don't hold up a locator orb (the owner). */
object GreenBallHits {
    private val landing = WeakHashMap<Player, MutableList<Int>>()

    fun due(player: Player, cycle: Int) {
        landing.getOrPut(player) { ArrayList(1) } += cycle
    }

    /** How many of [player]'s queued hits may be green balls, as of [cycle] (the queue lands them on [due]'s cycle or the next). */
    fun queued(player: Player, cycle: Int): Int {
        val cycles = landing[player] ?: return 0
        cycles.removeAll { it < cycle - 1 }
        return cycles.size
    }
}
