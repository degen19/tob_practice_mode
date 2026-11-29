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

/** The instance timer (`tob_instance_timer`): where the room is in its 4-tick cycle, in a box like the nylo counter's. */
object InstanceTimer {
    private val shown = java.util.WeakHashMap<Player, Int>()

    fun show(player: Player, tick: Int, eventBus: EventBus) {
        if (player !in shown) {
            player.ifOpenOverlay(TIMER, eventBus)
            player.ifSetEvents(BOX, -1..-1, IfEvent.Op1, IfEvent.Depth1)
            shown[player] = -1
        }
        if (shown[player] == tick) return
        shown[player] = tick
        player.runClientScript(SET.asRSCM(RSCMType.CLIENTSCRIPT), BOX.asRSCM(RSCMType.COMPONENT), "$tick")
    }

    fun close(player: Player, eventBus: EventBus) {
        if (shown.remove(player) == null) return
        if (player.ui.containsOverlay(TIMER)) player.ifCloseOverlay(TIMER, eventBus)
    }

    private const val TIMER = "interface.tob_instance_timer"
    private const val BOX = "component.tob_instance_timer:box"
    private const val SET = "clientscript.tob_nylo_count_set"
}
