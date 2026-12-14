package org.rsmod.game.entity

/**
 * Where a stall (Lunar spells, a Commorb) stops the caster moving. In the game only some places do (the owner: of the
 * Theatre's rooms, Bloat and Maiden); elsewhere a path carries on through it. Content registers its places here.
 */
public object StallRules {
    private val holdsIn = ArrayList<(Player) -> Boolean>()
    private val listeners = ArrayList<(Player, Int) -> Unit>()
    private val fromCastIn = ArrayList<(Player) -> Boolean>()

    public fun holdIn(where: (Player) -> Boolean) {
        holdsIn += where
    }

    public fun holdsMovement(player: Player): Boolean = holdsIn.any { it(player) }

    /**
     * Where the hold starts on the cast tick itself, so a path being walked takes no step that tick (Bloat: Blert,
     * 39 of 40 stalls cast mid-walk took no step on the cast tick; the owner's recordings, 12/14: 17 of 17 Humidifies).
     */
    public fun holdFromCastIn(where: (Player) -> Boolean) {
        fromCastIn += where
    }

    public fun holdsFromCast(player: Player): Boolean = fromCastIn.any { it(player) }

    /** Content hearing of every stall: who cast it and how many ticks it locks, on the cast tick. */
    public fun onStall(listener: (Player, Int) -> Unit) {
        listeners += listener
    }

    public fun stalled(player: Player, locked: Int) {
        for (listener in listeners) listener(player, locked)
    }
}
