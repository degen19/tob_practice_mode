package org.rsmod.api.player

import org.rsmod.game.entity.Player

/**
 * Spectators: someone watching a raid they're not in walks about it unseen and can't touch anything in it. Every op on
 * an npc, loc, obj or player (and spells or items used on them) from a spectator is dropped before it's handled,
 * but for the few locs [locAllowed] lets through.
 */
public object SpectatorGate {
    /** Set by the raids: whether [Player] is spectating now. */
    @Volatile public var spectating: (Player) -> Boolean = { false }

    /** Set by the raids: the locs a spectator may still use (a room's barrier, to walk through it). */
    @Volatile public var locAllowed: (Player, Int) -> Boolean = { _, _ -> false }

    /** Set by the raids: whether a spectator's click on interface [Int] is handled (their tabs may show someone else's). */
    @Volatile public var ifAllowed: (Player, Int) -> Boolean = { _, _ -> true }
}
