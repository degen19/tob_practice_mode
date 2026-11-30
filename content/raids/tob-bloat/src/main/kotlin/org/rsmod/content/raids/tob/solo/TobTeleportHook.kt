package org.rsmod.content.raids.tob.solo

import jakarta.inject.Inject
import org.rsmod.api.area.checker.AreaChecker
import org.rsmod.api.player.hook.PlayerTeleportValidateHook
import org.rsmod.api.player.hook.TeleportType
import org.rsmod.game.entity.Player

/**
 * Spell, tablet and item teleports can't leave the Theatre: from a room they take you back to the lobby, and in the
 * lobby they do nothing. Room mechanics move players with exempt or direct teleports, which never reach this hook.
 */
class TobTeleportHook @Inject constructor(private val raids: SoloRaids) : PlayerTeleportValidateHook {
    override fun validate(player: Player, type: TeleportType, areaChecker: AreaChecker): String? {
        if (raids.inLobby(player)) return "You're already in the Theatre lobby."
        if (raids.around(player) == null) return null
        raids.teleportedOut += player
        return "The Theatre pulls you back to the lobby."
    }
}
