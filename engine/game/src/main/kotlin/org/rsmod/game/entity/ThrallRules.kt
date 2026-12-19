package org.rsmod.game.entity

import org.rsmod.map.CoordGrid

/**
 * Where a thrall can't attack from. In the game a thrall left outside a room's barrier doesn't attack what is inside
 * it (the owner, 18 Dec). Content registers its places here.
 */
public object ThrallRules {
    private val blocks = ArrayList<(CoordGrid, Npc) -> Boolean>()

    /** [where] is true when a thrall standing on the tile can't attack the npc. */
    public fun blockWhen(where: (CoordGrid, Npc) -> Boolean) {
        blocks += where
    }

    public fun blocked(thrall: CoordGrid, target: Npc): Boolean = blocks.any { it(thrall, target) }
}
