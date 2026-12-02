package org.rsmod.api.net.rsprot.handlers

import net.rsprot.protocol.game.incoming.locs.OpLocV2
import net.rsprot.protocol.message.IncomingGameMessage
import net.rsprot.protocol.message.codec.incoming.MessageConsumer
import org.rsmod.api.player.SpectatorGate
import org.rsmod.game.entity.Player

fun interface MessageHandler<in T : IncomingGameMessage> : MessageConsumer<Player, T> {
    fun handle(player: Player, message: T)

    override fun consume(receiver: Player, message: T) {
        if (message.javaClass.simpleName.startsWith("Op") && SpectatorGate.spectating(receiver)) {
            if (!(message is OpLocV2 && SpectatorGate.locAllowed(receiver, message.id))) return
        }
        handle(receiver, message)
    }
}
