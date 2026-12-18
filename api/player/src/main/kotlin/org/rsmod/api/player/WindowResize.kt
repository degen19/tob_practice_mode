package org.rsmod.api.player

import org.rsmod.game.entity.Player

/** Told when a player's game window changes size (the client's window status), e.g. to lay a full-window interface out again. */
public object WindowResize {
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(Player) -> Unit>()

    public fun listen(listener: (Player) -> Unit) {
        listeners += listener
    }

    public fun changed(player: Player) {
        for (l in listeners) l(player)
    }
}
