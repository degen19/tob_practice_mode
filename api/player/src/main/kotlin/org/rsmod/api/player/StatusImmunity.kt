package org.rsmod.api.player

import org.rsmod.game.entity.Player

/**
 * Players nothing can poison, envenom or burn (the practice lobby's bots, set by its content): poison, venom and burn
 * check it before they take hold.
 */
public object StatusImmunity {
    @Volatile public var player: (Player) -> Boolean = { false }
}
