package org.rsmod.content.raids.tob.solo

import dev.openrune.definition.type.widget.IfEvent
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import org.rsmod.api.player.output.runClientScript
import org.rsmod.api.player.ui.ifCloseOverlay
import org.rsmod.api.player.ui.ifOpenOverlay
import org.rsmod.api.player.ui.ifSetEvents
import org.rsmod.events.EventBus
import org.rsmod.game.entity.Player

/** The Nylocas room's alive/cap counter (`tob_nylo_count`): the count in red at or over the cap, white under it. */
object NyloCount {
    private val shown = java.util.WeakHashMap<Player, String>()

    fun show(player: Player, alive: Int, cap: Int, eventBus: EventBus) {
        if (player !in shown) {
            player.ifOpenOverlay(COUNT, eventBus)
            player.ifSetEvents(BOX, -1..-1, IfEvent.Op1, IfEvent.Depth1)
            shown[player] = ""
        }
        val text = if (alive >= cap) "<col=$OVER_COL>$alive</col>/$cap" else "$alive/$cap"
        if (shown[player] == text) return
        shown[player] = text
        player.runClientScript(SET.asRSCM(RSCMType.CLIENTSCRIPT), BOX.asRSCM(RSCMType.COMPONENT), text)
    }

    fun close(player: Player, eventBus: EventBus) {
        if (shown.remove(player) == null) return
        if (player.ui.containsOverlay(COUNT)) player.ifCloseOverlay(COUNT, eventBus)
    }

    private const val COUNT = "interface.tob_nylo_count"
    private const val BOX = "component.tob_nylo_count:box"
    private const val SET = "clientscript.tob_nylo_count_set"
    private const val OVER_COL = "ff0000"
}
