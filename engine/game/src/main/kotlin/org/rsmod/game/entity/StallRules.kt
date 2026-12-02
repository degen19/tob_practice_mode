package org.rsmod.game.entity

/**
 * Where a stall (Lunar spells, a Commorb) stops the caster moving. In the game only some places do (the owner: of the
 * Theatre's rooms, Bloat and Maiden); elsewhere a path carries on through it. Content registers its places here.
 */
public object StallRules {
    private val holdsIn = ArrayList<(Player) -> Boolean>()
    private val listeners = ArrayList<(Player, Int) -> Unit>()

    public fun holdIn(where: (Player) -> Boolean) {
        holdsIn += where
    }

    public fun holdsMovement(player: Player): Boolean = holdsIn.any { it(player) }

    /** Content hearing of every stall: who cast it and how many ticks it locks, on the cast tick. */
    public fun onStall(listener: (Player, Int) -> Unit) {
        listeners += listener
    }

    public fun stalled(player: Player, locked: Int) {
        for (listener in listeners) listener(player, locked)
    }
}
