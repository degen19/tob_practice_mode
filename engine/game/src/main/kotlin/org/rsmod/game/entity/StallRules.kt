package org.rsmod.game.entity

/**
 * Where a stall (Lunar spells, a Commorb) stops the caster moving. In the game only some places do (the owner: of the
 * Theatre's rooms, Bloat and Maiden); elsewhere a path carries on through it. Content registers its places here.
 */
public object StallRules {
    private val holdsIn = ArrayList<(Player) -> Boolean>()

    public fun holdIn(where: (Player) -> Boolean) {
        holdsIn += where
    }

    public fun holdsMovement(player: Player): Boolean = holdsIn.any { it(player) }
}
