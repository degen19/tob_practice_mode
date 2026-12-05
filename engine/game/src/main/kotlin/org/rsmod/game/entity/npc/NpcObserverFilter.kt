package org.rsmod.game.entity.npc

/**
 * Which npcs each player's client is sent, decided per player: [accept] gets the player's slot and the npc's slot.
 * Everyone sees every npc unless content says otherwise. Called while npc info is built, so it must be quick and must
 * not change game state.
 */
public object NpcObserverFilter {
    @Volatile public var accept: (playerSlot: Int, npcSlot: Int) -> Boolean = { _, _ -> true }
}
