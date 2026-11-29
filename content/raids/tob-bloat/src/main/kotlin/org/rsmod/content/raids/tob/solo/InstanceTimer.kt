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

/** The instance timer (`tob_instance_timer`): the room's instance tick, 1 to 4, in a box moved and hidden like [NyloCount]. */
object InstanceTimer {
    private val shown = java.util.WeakHashMap<Player, Int>()

    fun show(player: Player, tick: Int, eventBus: EventBus) {
        if (player !in shown) {
            player.ifOpenOverlay(TIMER, TARGET, eventBus)
            player.ifSetEvents(BOX, -1..-1, IfEvent.Op1, IfEvent.Depth1)
            shown[player] = 0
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
    private const val TARGET = "component.toplevel_osrs_stretch:pvp_icons"
    const val BOX = "component.tob_instance_timer:box"
    private const val SET = "clientscript.tob_nylo_count_set"
}
