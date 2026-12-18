package org.rsmod.content.raids.tob.bloat

import org.rsmod.api.player.events.PlayerHitEvents
import org.rsmod.api.script.onEvent
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/** Bloat's flies pass on from a player as their hit lands on them. */
class BloatFliesScript : PluginScript() {
    override fun ScriptContext.startup() {
        onEvent<PlayerHitEvents.Impact> { bloatHitLanded(player, hit) }
    }
}
