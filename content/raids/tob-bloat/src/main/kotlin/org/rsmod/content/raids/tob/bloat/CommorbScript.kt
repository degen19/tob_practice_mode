package org.rsmod.content.raids.tob.bloat

import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.api.script.onOpHeld1
import org.rsmod.game.entity.StallRules
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * Commorb v2, from the supply chest: clicking it is a 2-tick stall. Where stalls stop you moving ([StallRules]: the Theatre)
 * it drops your target and your path (a Hunter kit keeps the target); elsewhere the path carries on.
 */
class CommorbScript : PluginScript() {
    override fun ScriptContext.startup() {
        onOpHeld1(COMMORB) {
            if (StallRules.holdsMovement(player)) player.clearInteractionRoute()
            // as a Lunar stall: the click's own tick still acts, and you act again STALL_TICKS after it
            val clicked = player.currentMapClock
            player.afterInteraction += { player.delay(clicked + STALL_TICKS - player.currentMapClock) }
        }
    }

    private companion object {
        const val COMMORB = "obj.slug2_crystal_ball"
        const val STALL_TICKS = 2
    }
}
