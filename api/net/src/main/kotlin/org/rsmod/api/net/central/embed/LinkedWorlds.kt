package org.rsmod.api.net.central.embed

import com.github.michaelbull.logging.InlineLogger
import java.security.MessageDigest
import java.sql.Connection
import org.rsmod.api.server.config.HopWorldYaml
import org.rsmod.api.server.config.ServerConfig

/**
 * The world that keeps the accounts lets its other worlds in: each of `worlds` gets its row in central, with the key it
 * has to name (the environment's [KEY], the same on every world). Without a key no other world is let in, and one that
 * was is shut out again.
 */
internal object LinkedWorlds {
    const val KEY = "OPENRUNE_LINK_KEY"
    private const val KEY_MIN = 32

    private val logger = InlineLogger()

    fun register(connection: Connection, config: ServerConfig, key: String?) {
        connection.prepareStatement("UPDATE worlds SET enabled = 0 WHERE world_id <> ?").use { ps ->
            ps.setInt(1, config.world)
            ps.executeUpdate()
        }
        val others = config.worlds.filter { it.id != config.world }
        if (key.isNullOrBlank() || others.isEmpty()) {
            return
        }
        require(key.length >= KEY_MIN) { "$KEY must be at least $KEY_MIN characters" }
        for (world in others) {
            connection.add(world, realmOf = config.world, keyHash = MessageDigest.getInstance("SHA-256").digest(key.trim().toByteArray()))
            logger.info { "World ${world.id} (${world.host}) may link to this world's accounts." }
        }
    }

    private fun Connection.add(world: HopWorldYaml, realmOf: Int, keyHash: ByteArray) {
        prepareStatement(UPSERT).use { ps ->
            ps.setInt(1, world.id)
            ps.setString(2, world.host)
            ps.setString(3, world.activity)
            ps.setInt(4, world.location)
            ps.setBytes(5, keyHash)
            ps.setInt(6, realmOf)
            check(ps.executeUpdate() == 1) { "World $realmOf has no realm to share with world ${world.id}" }
        }
    }

    private val UPSERT =
        """
        INSERT INTO worlds (world_id, flags, host, activity, location, enabled, world_key_sha256, realm_id)
        SELECT ?, 'MEMBERS', ?, ?, ?, 1, ?, realm_id FROM worlds WHERE world_id = ?
        ON CONFLICT (world_id) DO UPDATE
        SET host = EXCLUDED.host, activity = EXCLUDED.activity, location = EXCLUDED.location,
            enabled = 1, world_key_sha256 = EXCLUDED.world_key_sha256, realm_id = EXCLUDED.realm_id
        """.trimIndent()
}
