package org.rsmod.api.account.character.inv

import dev.openrune.types.InvScope
import dev.or2.sql.OpenRuneSql
import jakarta.inject.Inject
import org.rsmod.api.account.character.CharacterDataStage
import org.rsmod.api.account.character.CharacterMetadataList
import org.rsmod.api.account.persistence.GamePersistenceRscmKeys
import org.rsmod.api.db.DatabaseConnection
import org.rsmod.game.entity.Player

private typealias CharacterInventory = CharacterInventoryData.Inventory

private typealias CharacterObj = CharacterInventoryData.Obj

private data class SavedInventory(
    val internalName: String,
    val slots: List<CharacterObj?>,
)

public class CharacterInventoryPipeline
@Inject
constructor(private val applier: CharacterInventoryApplier) : CharacterDataStage.Pipeline {
    override fun append(connection: DatabaseConnection, metadata: CharacterMetadataList) {
        val inventories = selectInventories(connection, metadata)

        // Avoid a malformed query if no inventories exist.
        if (inventories.isEmpty()) {
            metadata.add(applier, CharacterInventoryData(inventories))
            return
        }

        val rowInventories = inventories.associateBy { "${it.characterId}|${it.invDbKey}" }

        val placeholders = (0 until inventories.size).joinToString(",") { "?" }
        val select =
            connection.prepareStatement(
                OpenRuneSql.text(
                    "game/inventory/select_objs_in_ids.sql",
                    "__IN__" to placeholders,
                ),
            )

        select.use {
            it.setInt(1, metadata.characterId)
            inventories.forEachIndexed { index, inventory ->
                it.setString(2 + index, inventory.invDbKey)
            }
            it.executeQuery().use { resultSet ->
                while (resultSet.next()) {
                    val cid = resultSet.getInt("character_id")
                    val invDb = resultSet.getString("inv")
                    val slot = resultSet.getInt("slot")
                    val objKey = GamePersistenceRscmKeys.decodeObjKey(resultSet.getString("obj"))
                    val count = resultSet.getInt("count")
                    val vars = resultSet.getInt("vars")

                    val inventory = rowInventories.getValue("$cid|$invDb")
                    inventory.objs[slot] = CharacterObj(objKey, count, vars)
                }
            }
        }

        metadata.add(applier, CharacterInventoryData(inventories))
    }

    private fun selectInventories(
        connection: DatabaseConnection,
        metadata: CharacterMetadataList,
    ): List<CharacterInventory> {
        val inventories = ArrayList<CharacterInventory>(4)

        val select =
            connection.prepareStatement(
                OpenRuneSql.text("game/inventory/select_inventories_for_character.sql"),
            )

        select.use {
            it.setInt(1, metadata.characterId)
            it.executeQuery().use { resultSet ->
                while (resultSet.next()) {
                    val characterId = resultSet.getInt("character_id")
                    val invDbKey = resultSet.getString("inv_type")
                    val invKey = GamePersistenceRscmKeys.decodeInvTypeKey(invDbKey)
                    inventories += CharacterInventory(characterId, invDbKey, invKey)
                }
            }
        }

        return inventories
    }

    override fun capture(player: Player): CharacterDataStage.Save {
        val inventories = player.invMap.values
            .filter { it.type.scope == InvScope.Perm }
            .map { inventory ->
                SavedInventory(
                    inventory.internalName,
                    inventory.indices.map { slot ->
                        inventory[slot]?.let {
                            CharacterObj(GamePersistenceRscmKeys.encodeObjKey(it.id), it.count, it.vars)
                        }
                    },
                )
            }
        return CharacterDataStage.Save { connection, characterId ->
            save(connection, characterId, inventories)
        }
    }

    private fun save(
        connection: DatabaseConnection,
        characterId: Int,
        persistentInvs: List<SavedInventory>,
    ) {
        deleteStaleInventories(connection, characterId, persistentInvs)

        ensureInventoryRows(connection, characterId, persistentInvs)

        val delete = connection.prepareStatement(DELETE_OBJS_NOT_IN_SLOTS)

        // Note: Not all database engines support `ON CONFLICT`. This syntax works with our current
        // database setup (PostgreSQL), but may need to be adapted for others (e.g., mysql uses
        // `ON DUPLICATE KEY UPDATE` for similar functionality).
        val upsert =
            connection.prepareStatement(
                OpenRuneSql.text("game/inventory/upsert_inventory_obj.sql"),
            )

        delete.use { delete ->
            upsert.use { upsert ->
                for (inventory in persistentInvs) {
                    val invTypeKey = GamePersistenceRscmKeys.encodeInvTypeKey(inventory.internalName)

                    delete.setInt(1, characterId)
                    delete.setString(2, invTypeKey)
                    delete.setObject(3, inventory.slots.indices.filter { inventory.slots[it] != null }.toIntArray())
                    delete.addBatch()

                    for (i in inventory.slots.indices) {
                        val obj = inventory.slots[i]
                        if (obj != null) {
                            upsert.setInt(1, characterId)
                            upsert.setString(2, invTypeKey)
                            upsert.setInt(3, i)
                            upsert.setString(4, obj.objKey)
                            upsert.setInt(5, obj.count)
                            upsert.setInt(6, obj.vars)
                            upsert.addBatch()
                        }
                    }
                }
                delete.executeBatch()
                upsert.executeBatch()
            }
        }
    }

    private fun deleteStaleInventories(
        connection: DatabaseConnection,
        characterId: Int,
        inventories: Collection<SavedInventory>,
    ) {
        // Important: This function assumes `inventory_objs` references `inventories` with
        // `ON DELETE CASCADE`, so deleting a parent inventory also deletes its associated
        // `inventory_objs` rows.
        if (inventories.isNotEmpty()) {
            val activeInvPlaceholders = (0 until inventories.size).joinToString(",") { "?" }
            val deleteStaleInventories =
                connection.prepareStatement(
                    OpenRuneSql.text(
                        "game/inventory/delete_inventories_not_in_types.sql",
                        "__IN__" to activeInvPlaceholders,
                    ),
                )

            deleteStaleInventories.use {
                it.setInt(1, characterId)
                inventories.forEachIndexed { index, inv ->
                    it.setString(2 + index, GamePersistenceRscmKeys.encodeInvTypeKey(inv.internalName))
                }
                it.executeUpdate()
            }
        } else {
            val deleteAllInventories =
                connection.prepareStatement(
                    OpenRuneSql.text("game/inventory/delete_all_inventories_for_character.sql"),
                )

            deleteAllInventories.use {
                it.setInt(1, characterId)
                it.executeUpdate()
            }
        }
    }

    private fun ensureInventoryRows(
        connection: DatabaseConnection,
        characterId: Int,
        inventories: Collection<SavedInventory>,
    ) {
        val insert =
            connection.prepareStatement(
                OpenRuneSql.text("game/inventory/insert_inventory_row_conflict_do_nothing.sql"),
            )

        insert.use {
            for (inventory in inventories) {
                it.setInt(1, characterId)
                it.setString(2, GamePersistenceRscmKeys.encodeInvTypeKey(inventory.internalName))
                it.addBatch()
            }
            it.executeBatch()
        }
    }

    internal companion object {
        /** One statement an inventory: the database may be an ocean away, and a bank has over a thousand empty slots. */
        const val DELETE_OBJS_NOT_IN_SLOTS =
            "DELETE FROM inventory_objs WHERE character_id = ? AND inv = ? AND slot <> ALL (?)"
    }
}
