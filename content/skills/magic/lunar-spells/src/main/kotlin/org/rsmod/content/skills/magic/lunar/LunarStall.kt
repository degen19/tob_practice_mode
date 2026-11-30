package org.rsmod.content.skills.magic.lunar

import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.game.entity.Player

/**
 * A Lunar stall: the cast tick's own action still goes off, then [locked] ticks are locked - no attacks, hits on the
 * caster held till it ends, and in combat the path held - and the tick after is actionable again, the held attack
 * going off on the same target. Spellbook Swap and Humidify lock 3 (a 4-tick cycle), NPC Contact 7, Hunter Kit 2.
 * [holdPath] false (NPC Contact): the path isn't held - walked or red-clicked, it carries on - and it ends on the last
 * locked tick, when the game would open the contact's chat (Blert: 222 of 223 Contacts cast on the move last step on the
 * cast + 6; the raid recordings 15 of 15).
 */
internal fun Player.stall(locked: Int, holdPath: Boolean = true) {
    val cast = currentMapClock
    afterInteraction += {
        val end = if (currentMapClock > cast) cast + locked else cast + locked + 1
        delay(end - currentMapClock)
        if (holdPath) pathHeldUntil = end else endPathAfter(end - 2)
    }
}

/** After the move on [tick], the path (and what it walks to) ends: no step on the stall's last locked tick. */
private fun Player.endPathAfter(tick: Int) {
    afterInteraction += { if (currentMapClock >= tick) clearInteractionRoute() else endPathAfter(tick) }
}

internal const val SHORT_STALL = 3
internal const val CONTACT_STALL = 7
internal const val HUNTER_KIT_STALL = 2
