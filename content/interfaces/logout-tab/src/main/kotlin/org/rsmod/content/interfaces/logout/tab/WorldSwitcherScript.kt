package org.rsmod.content.interfaces.logout.tab

import dev.openrune.definition.type.widget.IfEvent
import jakarta.inject.Inject
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.ui.ifClose
import org.rsmod.api.player.ui.ifOpenOverlay
import org.rsmod.api.player.ui.ifSetEvents
import org.rsmod.api.script.onIfOverlayButton
import org.rsmod.api.server.config.ServerConfig
import org.rsmod.events.EventBus
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.player.WorldHop
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * The World Switcher in the logout tab. The client draws it from its own world list and clicks a world by its number
 * (RuneLite's World Hopper clicks the same button); the hop is a logout that tells the client which world to log in to.
 */
class WorldSwitcherScript
@Inject
constructor(private val eventBus: EventBus, private val config: ServerConfig) : PluginScript() {
    override fun ScriptContext.startup() {
        onIfOverlayButton("component.logout:world_switcher") { player.openSwitcher() }
        onIfOverlayButton("component.worldswitcher:close") { player.closeSwitcher() }
        onIfOverlayButton("component.worldswitcher:logout") { leave() }
        onIfOverlayButton("component.worldswitcher:buttons") { hop(it.comsub) }
    }

    private fun Player.openSwitcher() {
        ifOpenOverlay("interface.worldswitcher", TAB, eventBus)
        ifSetEvents("component.worldswitcher:buttons", 0..Short.MAX_VALUE, IfEvent.Op1)
    }

    private fun Player.closeSwitcher() = ifOpenOverlay("interface.logout", TAB, eventBus)

    private fun ProtectedAccess.hop(world: Int) {
        if (world == config.world) {
            return mes("You're already on that world.")
        }
        val to = config.worlds.firstOrNull { it.id == world } ?: return mes("You can't switch to that world.")
        player.hopTo = WorldHop(to.id, to.host)
        leave()
    }

    private fun ProtectedAccess.leave() {
        player.ifClose(eventBus)
        logOut()
    }

    private companion object {
        const val TAB = "component.toplevel_osrs_stretch:side10"
    }
}
