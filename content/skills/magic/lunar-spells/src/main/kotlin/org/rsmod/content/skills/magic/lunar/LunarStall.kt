package org.rsmod.content.skills.magic.lunar

import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.StallRules

/**
 * A Lunar stall of [locked] ticks, counted from the tick the cast is processed: that tick's own action still goes off,
 * the ticks after it are locked - no attacks, hits on the caster held till it ends - and [locked] ticks after the cast
 * you act again, the held attack going off on the same target (the owner: a claw swing on 1 with Spellbook Swap clicked
 * then, stalled 2-4, the next swing on 5). Spellbook Swap and Humidify 3, NPC Contact 7, Hunter Kit 2.
 * Only where [StallRules] says so (the owner: of the Theatre's rooms, Bloat) does a stall stop you moving; elsewhere
 * the path carries on. [holdPath] false (NPC Contact): there, the path ends on the last locked tick, when the game would
 * open the contact's chat (Blert: 222 of 223 Contacts cast on the move last step on the cast + 6; recordings 15 of 15).
 */
internal fun Player.stall(locked: Int, holdPath: Boolean = true) {
    val cast = currentMapClock
    val holds = StallRules.holdsMovement(this)
    StallRules.stalled(this, locked)
    // the game's cast sets its delay before the cast tick's queues run: a hit due that tick waits out the stall too
    queuesHeldUntil = cast + locked
    afterInteraction += {
        val end = cast + locked
        delay(end - currentMapClock)
        if (holds) pathHeldUntil = end else if (!holdPath) endPathAfter(end - 1)
    }
}

/** After the move on [tick], the path (and what it walks to) ends: no step on the stall's last locked tick. */
private fun Player.endPathAfter(tick: Int) {
    afterInteraction += { if (currentMapClock >= tick) clearInteractionRoute() else endPathAfter(tick) }
}

internal const val SHORT_STALL = 3
internal const val CONTACT_STALL = 7
internal const val HUNTER_KIT_STALL = 2
