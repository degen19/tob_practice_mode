package org.rsmod.content.raids.tob.solo

/**
 * One tick's overkills ([SoloRoom.noteHit]): [K]'s bar was emptied by a hit that wasn't the last queued on it. The
 * four hits of dragon claws show the shape (the owner): the first pair killing, the second pair is still queued and
 * the death comes with the hit; the third hit killing, the fourth lands on the emptied bar that tick, the same; only
 * the fourth killing, with nothing queued behind it, leaves the death to the next tick.
 */
internal class Overkill<K> {
    private val emptied = HashSet<K>()
    private val overkills = HashSet<K>()

    /** A hit of [dealt] lands on [key] at [hitpoints], which can't go under [floor]; [queuedAfter]: a hit queued after this one is still to come. */
    fun note(key: K, hitpoints: Int, dealt: Int, floor: Int, queuedAfter: () -> Boolean) {
        if (hitpoints <= floor) {
            if (key in emptied) overkills += key
        } else if (hitpoints - dealt <= floor) {
            emptied += key
            if (queuedAfter()) overkills += key
        }
    }

    fun has(key: K): Boolean = key in overkills

    fun clear() {
        emptied.clear()
        overkills.clear()
    }
}
