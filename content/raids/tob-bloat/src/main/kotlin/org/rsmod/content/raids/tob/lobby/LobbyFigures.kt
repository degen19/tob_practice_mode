package org.rsmod.content.raids.tob.lobby

import jakarta.inject.Inject
import jakarta.inject.Singleton
import net.rsprot.protocol.game.incoming.misc.user.MoveGameClick
import org.rsmod.annotations.InternalApi
import org.rsmod.api.net.rsprot.HeadlessAvatars
import org.rsmod.api.net.rsprot.handlers.MoveGameClickHandler
import org.rsmod.api.random.GameRandom
import org.rsmod.api.registry.player.PlayerRegistry
import org.rsmod.api.registry.player.isSuccess
import org.rsmod.events.EventBus
import org.rsmod.game.MapClock
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.PlayerList
import org.rsmod.game.entity.player.SessionStateEvent
import org.rsmod.game.world.WorldType
import org.rsmod.map.CoordGrid

/**
 * The lobby's regulars on a world without the Theatre's bots (the UK): five figures who stand about the hall and
 * chat, and do nothing else - no account, no raids, nothing saved (the owner: show them, no bot access yet).
 */
@Singleton
class LobbyFigures
@Inject
constructor(
    private val registry: PlayerRegistry,
    private val playerList: PlayerList,
    private val avatars: HeadlessAvatars,
    private val eventBus: EventBus,
    private val mapClock: MapClock,
    private val random: GameRandom,
    private val moveClick: MoveGameClickHandler,
) {
    private var nextId = FIGURE_ID_BASE

    @OptIn(InternalApi::class)
    fun spawn(name: String, at: CoordGrid): Player? {
        val slot = playerList.nextFreeSlot() ?: return null
        val id = nextId++
        val player = Player()
        player.username = name.lowercase()
        player.displayName = name
        player.coords = at
        player.slotId = slot
        player.uuid = id
        player.accountId = -(id - FIGURE_ID_BASE + 1).toInt() - FIGURE_ACCOUNT_OFFSET
        player.characterId = player.accountId
        player.accountHash = id
        player.userId = id
        player.observerUUID = id
        player.worldType = WorldType.DEFAULT
        player.currentMapClock = mapClock.cycle
        player.appearance.bodyType = 0
        for ((slotIndex, range) in COLOURS.withIndex()) player.appearance.setColour(slotIndex, random.of(range))
        if (!registry.add(player).isSuccess()) return null
        eventBus.publish(SessionStateEvent.Login(player))
        eventBus.publish(SessionStateEvent.EngineLogin(player))
        avatars.attach(player)
        player.rebuildAppearance()
        return player
    }

    fun walk(player: Player, dest: CoordGrid) {
        moveClick.handle(player, MoveGameClick(dest.x, dest.z, 0))
    }

    private companion object {
        const val FIGURE_ID_BASE = 0x7f0000L
        const val FIGURE_ACCOUNT_OFFSET = 100_000
        val COLOURS = listOf(0..11, 0..15, 0..15, 0..5, 0..7)
    }
}
