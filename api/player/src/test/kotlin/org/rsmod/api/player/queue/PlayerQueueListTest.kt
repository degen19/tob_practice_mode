package org.rsmod.api.player.queue

import dev.openrune.ServerCacheManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import org.junit.jupiter.api.parallel.ResourceLock
import org.rsmod.game.queue.PlayerQueueList
import org.rsmod.game.queue.QueueCategory

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("ServerCacheManager")
class PlayerQueueListTest {
    @Test
    fun `a handler clearing queues while the list is walked leaves the counts right`() {
        val list = PlayerQueueList()
        list.add(HIT, QueueCategory.Strong, 0)
        list.add(HIT, QueueCategory.Strong, 0)
        list.add(OTHER, QueueCategory.Weak, 0)
        val iterator = checkNotNull(list.iterator())
        var seen = 0
        while (iterator.hasNext()) {
            iterator.next()
            seen++
            iterator.remove()
            list.removeAll(HIT)
        }
        iterator.cleanUp()
        assertEquals(2, seen)
        assertEquals(0, list.size)
        assertEquals(0, list.strongQueues)
        list.add(HIT, QueueCategory.Strong, 0)
        assertEquals(1, list.size)
        assertEquals(1, list.strongQueues)
    }

    @Test
    fun `removing the current queue twice only counts once`() {
        val list = PlayerQueueList()
        list.add(HIT, QueueCategory.Strong, 0)
        list.add(OTHER, QueueCategory.Strong, 0)
        val iterator = checkNotNull(list.iterator())
        iterator.next()
        list.removeAll(HIT)
        iterator.remove()
        assertEquals(1, list.size)
        assertEquals(1, list.strongQueues)
        assertFalse(HIT in list)
    }

    private companion object {
        const val HIT = "queue.hit"
        const val OTHER = "queue.death"

        @JvmStatic
        @BeforeAll
        fun cache() {
            ServerCacheManager.init(240).close()
        }
    }
}
