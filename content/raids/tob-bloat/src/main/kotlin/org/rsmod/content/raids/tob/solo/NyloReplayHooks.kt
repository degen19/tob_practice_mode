package org.rsmod.content.raids.tob.solo

import org.rsmod.game.entity.Player

/**
 * The dev replay mode's hold on a Nylocas room (set only by the PC's bot module, from `TOB_NYLO_REPLAY`): a recorded
 * real room's waves on their ticks, its nylos' hitpoints as they fell, its splits' colours and pillars and the players its
 * aggressive ones went for, so that the room's own pathing and bites can be held up against the real room's.
 */
object NyloReplayHooks {
    @Volatile var active: Replay? = null

    interface Replay {
        /** The real room's tick wave 1 spawned on; the room lines its own up to it. */
        val wave1: Int

        /** The real room's tick wave [n] spawned on, or null to let the room decide. */
        fun waveAt(n: Int): Int?

        /** Hitpoints to set on the real room's tick [b]: (nylo key, hitpoints). */
        fun hpAt(b: Int): List<Pair<String, Int>>?

        /** How many hitsplats showed on nylo [key] on the real room's tick [b] it was killed on. */
        fun splats(key: String, b: Int): Int = 0

        fun splitStyle(key: String): Char?

        fun splitPillar(key: String): String?

        /** The real room's tick a big's splits came out on. */
        fun splitAt(key: String): Int?

        /** The player an aggressive nylo went for. */
        fun chase(key: String): Player?
    }
}
