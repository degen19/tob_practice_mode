package org.rsmod.content.skills.magic.lunar

import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.StallRules

/**
 * A Lunar stall: the cast tick's own action still goes off, then [locked] ticks are locked - no attacks, hits on the
 * caster held till it ends - and the tick after is actionable again, the held attack
 * going off on the same target. Spellbook Swap and Humidify lock 3 (a 4-tick cycle), NPC Contact 7, Hunter Kit 2.
 * Only where [StallRules] says so (the owner: of the Theatre's rooms, Bloat) does a stall stop you moving; elsewhere
 * the path carries on. [holdPath] false (NPC Contact): there, the path ends on the last locked tick, when the game would
 * open the contact's chat (Blert: 222 of 223 Contacts cast on the move last step on the cast + 6; recordings 15 of 15).
 */
internal fun Player.stall(locked: Int, holdPath: Boolean = true) {
    val cast = currentMapClock
    val holds = StallRules.holdsMovement(this)
    StallRules.stalled(this, locked)
    afterInteraction += {
        val end = if (currentMapClock > cast) cast + locked else cast + locked + 1
        delay(end - currentMapClock)
        if (holds) pathHeldUntil = end else if (!holdPath) endPathAfter(end - 2)
    }
}

/** After the move on [tick], the path (and what it walks to) ends: no step on the stall's last locked tick. */
private fun Player.endPathAfter(tick: Int) {
    afterInteraction += { if (currentMapClock >= tick) clearInteractionRoute() else endPathAfter(tick) }
}

internal const val SHORT_STALL = 3
internal const val CONTACT_STALL = 7
internal const val HUNTER_KIT_STALL = 2
