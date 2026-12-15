package org.rsmod.content.raids.tob.lobby

import org.rsmod.api.attr.AttributeKey
import org.rsmod.content.raids.tob.solo.PlanRoom
import org.rsmod.content.raids.tob.solo.RoomPlan
import org.rsmod.game.entity.Player

/** A saved procedure: the room plan and the team size it was written for. */
data class SavedProcedure(val size: Int, val plan: RoomPlan)

/**
 * A player's saved procedures, [PER_ROOM] for each room, kept with their character. A procedure is a line of text
 * (seats, settings and attack lines; see [RoomPlan.encode]), which no varp can hold: it's a persisted attribute.
 */
object SavedProcedures {
    const val PER_ROOM = 5
    private val KEY = AttributeKey<MutableMap<String, String>>(persistenceKey = "tob_procedures")

    private fun slotKey(room: PlanRoom, slot: Int): String = "${room.name.lowercase()}.$slot"

    fun get(player: Player, room: PlanRoom, slot: Int): SavedProcedure? {
        val text = player.attr[KEY]?.get(slotKey(room, slot)) ?: return null
        val bar = text.indexOf('|')
        if (bar <= 0) return null
        val size = text.substring(0, bar).toIntOrNull() ?: return null
        return SavedProcedure(size, RoomPlan.decode(room, text.substring(bar + 1)))
    }

    fun save(player: Player, room: PlanRoom, slot: Int, saved: SavedProcedure) {
        require(slot in 1..PER_ROOM) { "no procedure slot $slot" }
        val map = HashMap(player.attr[KEY] ?: emptyMap())
        map[slotKey(room, slot)] = "${saved.size}|${saved.plan.encode()}"
        player.attr[KEY] = map
    }

    fun delete(player: Player, room: PlanRoom, slot: Int) {
        val map = HashMap(player.attr[KEY] ?: return)
        map.remove(slotKey(room, slot))
        player.attr[KEY] = map
    }
}
