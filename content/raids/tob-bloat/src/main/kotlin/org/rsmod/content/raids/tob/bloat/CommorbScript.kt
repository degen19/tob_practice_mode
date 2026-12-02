package org.rsmod.content.raids.tob.bloat

import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.api.script.onOpHeld1
import org.rsmod.game.entity.StallRules
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * Commorb v2, from the supply chest: clicking it is a 2-tick stall. Where stalls stop you moving ([StallRules]: Bloat)
 * it drops your target and your path (a Hunter kit keeps the target); elsewhere the path carries on.
 */
class CommorbScript : PluginScript() {
    override fun ScriptContext.startup() {
        onOpHeld1(COMMORB) {
            if (StallRules.holdsMovement(player)) player.clearInteractionRoute()
            // locked the two ticks after the click; the one after that is actionable again
            delay(STALL_TICKS + 1)
        }
    }

    private companion object {
        const val COMMORB = "obj.slug2_crystal_ball"
        const val STALL_TICKS = 2
    }
}
