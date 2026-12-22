package org.rsmod.api.account.character

import dev.or2.central.account.CharacterData
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Which world a character is online on, by the mark its world keeps on its row and refreshes while it is. */
public object OnlineSession {
    /** Without a refresh for this long the world that had it is gone, and it may log in anywhere. */
    public const val STALE_SECONDS: Long = 120L

    public fun heldElsewhere(character: CharacterData, world: Int, now: LocalDateTime): Boolean =
        heldElsewhere(character.onlineCentralWorldId, character.onlineSessionHeartbeat, world, now)

    public fun heldElsewhere(onlineWorld: Int?, heartbeat: LocalDateTime?, world: Int, now: LocalDateTime): Boolean =
        onlineWorld != null && heartbeat != null && onlineWorld != world &&
            ChronoUnit.SECONDS.between(heartbeat, now) <= STALE_SECONDS
}
