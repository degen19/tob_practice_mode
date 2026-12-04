package org.rsmod.api.net.rsprot.handlers

import net.rsprot.protocol.game.incoming.buttons.If3Button
import net.rsprot.protocol.game.incoming.buttons.IfButtonD
import net.rsprot.protocol.game.incoming.buttons.IfButtonT
import net.rsprot.protocol.game.incoming.buttons.IfSubOp
import net.rsprot.protocol.game.incoming.locs.OpLocV2
import net.rsprot.protocol.message.IncomingGameMessage
import net.rsprot.protocol.message.codec.incoming.MessageConsumer
import org.rsmod.api.player.SpectatorGate
import org.rsmod.game.entity.Player

fun interface MessageHandler<in T : IncomingGameMessage> : MessageConsumer<Player, T> {
    fun handle(player: Player, message: T)

    override fun consume(receiver: Player, message: T) {
        if (SpectatorGate.spectating(receiver)) {
            if (message.javaClass.simpleName.startsWith("Op") && !(message is OpLocV2 && SpectatorGate.locAllowed(receiver, message.id))) return
            val ifId =
                when (message) {
                    is If3Button -> message.interfaceId
                    is IfSubOp -> message.interfaceId
                    is IfButtonD -> message.selectedInterfaceId
                    is IfButtonT -> message.selectedInterfaceId
                    else -> -1
                }
            if (ifId >= 0 && !SpectatorGate.ifAllowed(receiver, ifId)) return
        }
        handle(receiver, message)
    }
}
