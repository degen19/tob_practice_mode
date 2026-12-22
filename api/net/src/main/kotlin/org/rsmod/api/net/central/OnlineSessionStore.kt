package org.rsmod.api.net.central

import com.github.michaelbull.logging.InlineLogger
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.LocalDateTime
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.rsmod.api.account.character.OnlineSession
import org.rsmod.api.account.character.main.CharacterAccountRepository
import org.rsmod.api.db.DatabaseConnection
import org.rsmod.api.db.jdbc.GameDatabase
import org.rsmod.api.server.config.ServerConfig
import org.rsmod.game.world.WorldType

/**
 * Keeps each character's online mark (see [OnlineSession]) from the game thread's events, in their order, without
 * the game waiting on the database: it may be another world's, an ocean away. Only a login takes a character, by
 * [claim]; a refresh or a clear that comes late leaves another world's mark be.
 */
@Singleton
public class OnlineSessionStore
@Inject
constructor(
    private val database: GameDatabase,
    private val repository: CharacterAccountRepository,
    private val config: ServerConfig,
) {
    private val logger = InlineLogger()

    private val executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "online-sessions").apply { isDaemon = true }
        }

    /** Takes the character for this world, waiting for the answer (see [CharacterAccountRepository.claimOnlineSession]). */
    public fun claim(characterId: Int, worldType: WorldType, loadedLastLogout: LocalDateTime?): Boolean =
        database.withTransactionBlocking(worldType.key) { connection ->
            repository.claimOnlineSession(connection, characterId, config.world, loadedLastLogout)
        }

    public fun refresh(characterIds: List<Int>, worldType: WorldType) {
        run("online marks of ${characterIds.size} characters", worldType) { connection ->
            for (characterId in characterIds) {
                if (!heldElsewhere(connection, characterId)) {
                    repository.setOnlineSession(connection, characterId, config.world)
                }
            }
        }
    }

    public fun clear(characterId: Int, worldType: WorldType) {
        run("cleared online mark of characterId=$characterId", worldType) { connection ->
            if (!heldElsewhere(connection, characterId)) {
                repository.clearOnlineSession(connection, characterId)
            }
        }
    }

    private fun heldElsewhere(connection: DatabaseConnection, characterId: Int): Boolean =
        repository.isActiveSessionOnOtherWorld(connection, characterId, config.world, OnlineSession.STALE_SECONDS)

    public fun run(what: String, worldType: WorldType? = null, block: (DatabaseConnection) -> Unit) {
        executor.execute {
            try {
                database.withTransactionBlocking(worldType?.key, block)
            } catch (e: Exception) {
                logger.warn(e) { "Could not store the $what" }
            }
        }
    }

    /** Waits for what's queued, as the world shuts down. */
    public fun finish() {
        executor.shutdown()
        executor.awaitTermination(FINISH_SECONDS, TimeUnit.SECONDS)
    }

    private companion object {
        private const val FINISH_SECONDS = 10L
    }
}
