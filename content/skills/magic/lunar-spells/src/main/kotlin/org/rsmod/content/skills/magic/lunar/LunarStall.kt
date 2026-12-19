package org.rsmod.content.skills.magic.lunar

import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.StallRules

/**
 * A Lunar stall of [locked] ticks, counted from the tick the cast is processed: that tick's own action still goes off,
 * the ticks after it are locked - no attacks, hits on the caster held till it ends - and [locked] ticks after the cast
 * you act again, the held attack going off on the same target (the owner: a claw swing on 1 with Spellbook Swap clicked
 * then, stalled 2-4, the next swing on 5). Spellbook Swap and Humidify 3, NPC Contact 7, Hunter Kit 2 ([stallMoving]).
 * Spellbook Swap and Humidify hold the path from the cast tick until the stall ends, everywhere and whatever
 * is clicked meanwhile (the owner, 18 Dec; raid recordings: no step inside 224 of 224 casts made mid-walk that took no
 * step on their cast tick, and the recorder's walk clicks during one 108 of 117); a red click's path to something
 * standing still carries on (see Player's movement halt). NPC Contact ([holdPath] false) holds only where [StallRules]
 * says so - a walk carries on through it at Sotetseg's maze (raid recordings 33 of 33) - and its path ends on the last
 * locked tick, when the game would open the contact's chat (Blert: 222 of 223 Contacts cast on the move last step on
 * the cast + 6; the owner's recordings, 12/5: walk-here ones held all 7 ticks, then no path).
 */
internal fun Player.stall(locked: Int, holdPath: Boolean = true) {
    val cast = currentMapClock
    val end = cast + locked
    stallCastOnTheMove = hasMovedPreviousCycle
    val holds = holdPath || StallRules.holdsMovement(this)
    StallRules.stalled(this, locked)
    if (holdPath || (holds && StallRules.holdsFromCast(this))) pathHeldUntil = end
    // the game's cast sets its delay before the cast tick's queues run: a hit due that tick waits out the stall too
    queuesHeldUntil = end
    stallEndsAt = end
    afterInteraction += {
        delay(end - currentMapClock)
        if (holds) pathHeldUntil = end
        if (!holdPath) endPathAfter(end - 1)
    }
}

/** After the move on [tick], the path (and what it walks to) ends: no step on the stall's last locked tick. */
/**
 * Hunter Kit's stall: its [locked] ticks hold hits and actions, never the path - the caster walks straight through it
 * (the owner's entry-mode recording, 18 Dec: 2 tiles a tick on the cast tick and the next, 3 of 3, its hits held).
 */
internal fun Player.stallMoving(locked: Int) {
    val end = currentMapClock + locked
    StallRules.stalled(this, locked)
    queuesHeldUntil = end
    stallEndsAt = end
    afterInteraction += { delay(end - currentMapClock) }
}

private fun Player.endPathAfter(tick: Int) {
    afterInteraction += { if (currentMapClock >= tick) clearInteractionRoute() else endPathAfter(tick) }
}

internal const val SHORT_STALL = 3
internal const val CONTACT_STALL = 7
internal const val HUNTER_KIT_STALL = 2
