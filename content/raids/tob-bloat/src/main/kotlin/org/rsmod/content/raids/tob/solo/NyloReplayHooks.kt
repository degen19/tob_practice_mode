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

        /** The first wave the recording saw (a spectator who joined late); the room starts there, on [wave1]'s tick. */
        val firstWave: Int get() = 1

        /** Pillar [name]'s hitpoints, in percent, when the recording started. */
        fun pillarStart(name: String): Int? = null

        /** The real room's tick wave [n] spawned on, or null to let the room decide. */
        fun waveAt(n: Int): Int?

        /** Hitpoints to set on the real room's tick [b]: (nylo key, hitpoints). */
        fun hpAt(b: Int): List<Pair<String, Int>>?

        /** Whether a hitsplat showed on nylo [key] after the one that killed it, on the real room's tick [b]. */
        fun hitAfterKill(key: String, b: Int): Boolean = false

        /** Where big nylo [key] stood (room-local) at the end of the real room's tick [b], dying too. */
        fun bigAt(key: String, b: Int): Pair<Int, Int>? = null

        /** The nylos an Ice Barrage froze on the real room's tick [b]. */
        fun freezes(b: Int): List<String> = emptyList()

        fun splitStyle(key: String): Char?

        fun splitPillar(key: String): String?

        /** The real room's tick a big's splits came out on. */
        fun splitAt(key: String): Int?

        /** The player an aggressive nylo went for. */
        fun chase(key: String): Player?

        /** The player aggressive nylo [key] had picked as of the real room's tick [b] (it picks one every tick). */
        fun chaseAt(key: String, b: Int): Player? = null

        /** Where [player] stood (room-local) at the end of the real room's tick [b]. */
        fun playerAt(player: Player, b: Int): Pair<Int, Int>? = null
    }
}
