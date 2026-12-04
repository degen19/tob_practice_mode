package org.rsmod.content.raids.tob.solo

import jakarta.inject.Inject
import org.rsmod.api.player.hook.GroundItemDropContext
import org.rsmod.api.player.hook.GroundItemDropParams
import org.rsmod.api.player.hook.PlayerGroundItemDropHook

/** Anything dropped in the lobby is gone after a minute, to keep the hall (and the server) light (the owner). */
class LobbyDrops @Inject constructor(private val raids: SoloRaids) : PlayerGroundItemDropHook {
    override fun adjustDrop(context: GroundItemDropContext, duration: Int, reveal: Int): GroundItemDropParams? {
        if (!raids.inLobby(context.player)) return null
        return GroundItemDropParams(duration = minOf(duration, LOBBY_DROP_TICKS), reveal = minOf(reveal, LOBBY_DROP_TICKS))
    }

    private companion object {
        const val LOBBY_DROP_TICKS = 100
    }
}
