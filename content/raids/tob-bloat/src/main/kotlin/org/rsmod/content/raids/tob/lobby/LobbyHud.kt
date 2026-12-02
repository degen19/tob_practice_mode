package org.rsmod.content.raids.tob.lobby

import jakarta.inject.Inject
import org.rsmod.api.script.onEvent
import org.rsmod.api.game.process.GameLifecycle
import org.rsmod.content.raids.tob.solo.SoloDeps
import org.rsmod.content.raids.tob.solo.SoloRaids
import org.rsmod.content.raids.tob.solo.TobHud
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.PlayerList
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * The party's orbs top left while you wait in the lobby. The game itself only draws them inside the raid; the lobby is
 * an instance here, so the HUD's in-raid state shows them with no bar.
 */
class LobbyHud
@Inject
constructor(
    private val d: SoloDeps,
    private val raids: SoloRaids,
    private val parties: TobParties,
    private val players: PlayerList,
) : PluginScript() {
    private val shown = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Player, Boolean>())

    override fun ScriptContext.startup() {
        onEvent<GameLifecycle.StartCycle> { if (d.mapClock.cycle % REFRESH == 0) refresh() }
    }

    private fun refresh() {
        for (player in players) {
            val party = parties[player.username]?.takeIf { raids.inLobby(player) && parties.inParty(player.username) }
            if (party != null) {
                if (player !in shown) TobHud.open(player, d.eventBus)
                shown += player
                val members = party.members.mapNotNull { name -> players.firstOrNull { it.username.equals(name, ignoreCase = true) } }
                TobHud.update(player, null, members)
            } else if (shown.remove(player) && raids.around(player) == null) {
                TobHud.close(player, d.eventBus)
            }
        }
        shown.removeAll { !it.isSlotAssigned }
    }

    private companion object {
        const val REFRESH = 2
    }
}
