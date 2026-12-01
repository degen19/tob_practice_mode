package org.rsmod.content.raids.tob.solo

import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.game.entity.Player
import org.rsmod.map.CoordGrid

/** What the Theatre asks of its bots, on a world that has them ([SoloRaids.bots]; none on the player-only build). */
interface TobBotHooks {
    fun isBot(player: Player): Boolean

    /** A bot in plain clothes at [at] (the lobby's wanderers); null if it can't log in. */
    fun spawn(name: String, at: CoordGrid): Player?

    fun walk(bot: Player, to: CoordGrid)

    fun remove(bot: Player)

    /** Watching a bot team, so not free to start a room. */
    fun busy(player: Player): Boolean

    /** [player] leaving a bot team's room (or stopping watching one) for the lobby: true if it was one. */
    fun leave(player: Player): Boolean

    /** Ticks [room] if bots play it: true when that was the room's whole tick. */
    fun tick(room: SoloRoom): Boolean

    fun autopiloted(player: Player): Boolean

    /** The room a test run sends [player] on to instead of the next one, if any. */
    fun nextRoom(player: Player): TobRoom?

    fun toggleAuto(player: Player)

    /** The lobby's Start for a [group] with bot seats: null once it's done, else why it can't be. */
    fun startGroup(leader: Player, group: TobGroup, where: TobRoom, access: ProtectedAccess?): String?
}
