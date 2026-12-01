package org.rsmod.content.raids.tob.solo

import dev.openrune.definition.type.widget.IfEvent
import org.rsmod.api.player.ui.ifCloseOverlay
import org.rsmod.api.player.ui.ifOpenOverlay
import org.rsmod.api.player.ui.ifSetEvents
import org.rsmod.events.EventBus
import org.rsmod.game.entity.Player
import org.rsmod.map.CoordGrid

/**
 * Tile pings' way in (`tob_ping`): an empty overlay open for the whole raid. A ping is two clicks on its one component
 * in the same tick, op 1 with the slot set to the tile's x in the player's scene, then op 2 with its z: the component's
 * 256 children (made by `tob_ping_init`) are there so RuneLite's client will click those slots (SERVER_DATA.md §7).
 */
object TobPing {
    fun open(player: Player, eventBus: EventBus) {
        if (player.ui.containsOverlay(INTERFACE)) return
        player.ifOpenOverlay(INTERFACE, TARGET, eventBus)
        player.ifSetEvents(BUTTON, 0..SUB_MAX, IfEvent.Op1, IfEvent.Op2)
    }

    fun close(player: Player, eventBus: EventBus) {
        if (player.ui.containsOverlay(INTERFACE)) player.ifCloseOverlay(INTERFACE, eventBus)
    }

    private val pendingX = java.util.WeakHashMap<Player, Pair<Int, Int>>()

    /** Op 1: the tile's scene x, kept for the op 2 that follows it. */
    fun x(player: Player, comsub: Int, tick: Int) {
        if (comsub in 0..SUB_MAX) pendingX[player] = comsub to tick
    }

    /** Op 2: the tile, from this z and the x sent the same tick, on the player's level; null without one. */
    fun tile(player: Player, comsub: Int, tick: Int): CoordGrid? {
        val (x, at) = pendingX.remove(player) ?: return null
        val base = player.buildArea
        if (at != tick || base == CoordGrid.NULL || comsub !in 0..SUB_MAX) return null
        return CoordGrid(base.x + x, base.z + comsub, player.coords.level)
    }

    const val BUTTON = "component.tob_ping:ping"
    private const val INTERFACE = "interface.tob_ping"
    private const val TARGET = "component.toplevel_osrs_stretch:helper"
    private const val SUB_MAX = 0xff
}
