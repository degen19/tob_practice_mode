package org.rsmod.content.skills.magic.lunar

import org.rsmod.game.entity.Player

/**
 * A Lunar stall: the cast tick's own action still goes off, then [locked] ticks are locked - no attacks, hits on the
 * caster held till it ends, and in combat the path held - and the tick after is actionable again, the held attack
 * going off on the same target. Spellbook Swap and Humidify lock 3 (a 4-tick cycle), NPC Contact 7, Hunter Kit 2.
 */
internal fun Player.stall(locked: Int) {
    val cast = currentMapClock
    afterInteraction += {
        val end = if (currentMapClock > cast) cast + locked else cast + locked + 1
        delay(end - currentMapClock)
        pathHeldUntil = end
    }
}

internal const val SHORT_STALL = 3
internal const val CONTACT_STALL = 7
internal const val HUNTER_KIT_STALL = 2
