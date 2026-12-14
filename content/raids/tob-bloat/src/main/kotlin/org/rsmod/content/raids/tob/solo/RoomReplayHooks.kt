package org.rsmod.content.raids.tob.solo

/**
 * The dev replay mode's hold on the other rooms (set only by the PC's bot module, from `TOB_ROOM_REPLAY`): a recorded
 * real room's random choices and its boss's hitpoints, so that the room's own rules can be held up against the real
 * room tick by tick. Ticks are the room's own (its tick 0 is the first a player stands inside).
 */
object RoomReplayHooks {
    @Volatile var bloat: BloatReplay? = null

    @Volatile var xarpus: XarpusReplay? = null

    interface BloatReplay {
        /** His south-west tile (room-local) at the end of tick 0, and which way he walks the loop (1 anticlockwise). */
        val start: Triple<Int, Int, Int>?

        /** The real Bloat turned on this tick. */
        fun turns(t: Int): Boolean

        /** The real Bloat went down on this tick. */
        fun downs(t: Int): Boolean

        /** His health bar at the end of this tick (out of 160), or null where it didn't change. */
        fun bar(t: Int): Int?

        /** How many hitsplats landed on him this tick (below 40% each one flips his speed). */
        fun splats(t: Int): Int
    }

    interface XarpusReplay {
        /** Where the [n]th exhumed (from 0) came up: its tile less his south-west tile. */
        fun exhumed(n: Int): Pair<Int, Int>?

        /** His health bar at the end of this tick (out of 100), or null where it didn't change. */
        fun xarpusBar(t: Int): Int?

        /** The quarter (0 NE, 1 SE, 2 SW, 3 NW) of his [n]th stare in phase 3, from 0. */
        fun gaze(n: Int): Int?

        /** How many times his [n]th spit bounced, from 0. */
        fun bounces(n: Int): Int?

        /** The order he spat at the party in (indices into the owner and then the helpers), or null for his own. */
        fun spitOrder(): List<Int>?
    }
}
