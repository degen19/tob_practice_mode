package org.rsmod.content.other.trading

import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.types.ItemServerType
import dev.openrune.types.aconverted.interf.IfButtonOp
import dev.openrune.types.util.UncheckedType
import jakarta.inject.Inject
import net.rsprot.protocol.common.game.outgoing.inv.InventoryObject
import net.rsprot.protocol.game.outgoing.inv.UpdateInvFull
import org.rsmod.api.player.ironman.IronmanRestrictions
import org.rsmod.api.player.output.ChatType
import org.rsmod.api.player.output.ClientScripts
import org.rsmod.api.player.output.GameMessage
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.output.runClientScript
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.startInvTransmit
import org.rsmod.api.player.stopInvTransmit
import dev.openrune.definition.type.widget.IfEvent
import org.rsmod.api.player.ui.ifClose
import org.rsmod.api.player.ui.ifOpenMainSidePair
import org.rsmod.api.player.ui.ifSetEvents
import org.rsmod.api.player.ui.ifSetText
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.api.script.advanced.onOpPlayer4
import org.rsmod.api.script.onIfClose
import org.rsmod.api.script.onIfModalButton
import org.rsmod.api.script.onPlayerLogin
import org.rsmod.api.script.onPlayerLogout
import org.rsmod.events.EventBus
import org.rsmod.game.entity.Player
import org.rsmod.game.inv.InvObj
import org.rsmod.game.inv.Inventory
import org.rsmod.game.type.isAssociatedWith
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

public class TradeScript @Inject constructor(private val eventBus: EventBus) : PluginScript() {
    private val trades = HashMap<Player, Trade>()
    private val requests = HashMap<Player, Request>()

    override fun ScriptContext.startup() {
        onOpPlayer4 { request(player, it.target) }
        onIfModalButton("component.tradeside:side_layer") { offer(it.comsub, it.op, it.obj) }
        onIfModalButton("component.trademain:your_offer") { remove(it.comsub, it.op, it.obj) }
        onIfModalButton("component.trademain:accept") { if (it.op == IfButtonOp.Op1) accept(player, confirm = false) }
        onIfModalButton("component.trademain:decline") { if (it.op == IfButtonOp.Op1) decline(player) }
        onIfModalButton("component.tradeconfirm:trade2accept") { if (it.op == IfButtonOp.Op1) accept(player, confirm = true) }
        onIfModalButton("component.tradeconfirm:trade2decline") { if (it.op == IfButtonOp.Op1) decline(player) }
        onIfClose("interface.trademain") { closed(player) }
        onIfClose("interface.tradeconfirm") { closed(player) }
        onPlayerLogout {
            requests.remove(player)
            trades[player]?.let { end(it) }
        }
        onPlayerLogin { player.returnLeftOffer() }
    }

    private fun request(player: Player, target: Player) {
        if (IronmanRestrictions.blockTrade(player, target)) return
        if (player === target || !target.isSlotAssigned) return
        if (trades.containsKey(player)) return
        if (trades.containsKey(target)) {
            player.mes("Other player is busy at the moment.")
            return
        }
        val theirs = requests[target]
        if (theirs != null && theirs.target === player && player.currentMapClock - theirs.at <= REQUEST_TICKS) {
            start(target, player)
            return
        }
        requests[player] = Request(target, player.currentMapClock)
        player.mes("Sending trade offer...")
        GameMessage.requestMes(target, "wishes to trade with you.", player.displayName, ChatType.TradeReq)
    }

    private fun start(a: Player, b: Player) {
        requests.remove(a)
        requests.remove(b)
        val trade = Trade(a, b)
        trades[a] = trade
        trades[b] = trade
        for (p in trade.both) {
            VarPlayerIntMapSetter.set(p, "varp.traderemoved", 0)
            VarPlayerIntMapSetter.set(p, "varp.traderemoved_other", 0)
            p.startInvTransmit(p.offerInv())
            openMain(trade, p)
        }
        refresh(trade)
    }

    private fun openMain(trade: Trade, p: Player) {
        val other = trade.other(p)
        p.ifOpenMainSidePair("interface.trademain", "interface.tradeside", -1, -1, eventBus)
        p.runClientScript(PARTNER_SET.asRSCM(RSCMType.CLIENTSCRIPT), other.displayName)
        p.runClientScript(
            MAIN_INIT.asRSCM(RSCMType.CLIENTSCRIPT),
            "component.trademain:universe".asRSCM(RSCMType.COMPONENT),
            "component.trademain:your_offer".asRSCM(RSCMType.COMPONENT),
            "component.trademain:your_removed".asRSCM(RSCMType.COMPONENT),
            "component.trademain:other_offer".asRSCM(RSCMType.COMPONENT),
            "component.trademain:other_removed".asRSCM(RSCMType.COMPONENT),
            "component.trademain:accept_text".asRSCM(RSCMType.COMPONENT),
        )
        p.ifSetText("component.trademain:title", "Trading with: ${other.displayName}")
        p.ifSetEvents("component.trademain:your_offer", 0 until OFFER_SIZE, IfEvent.Op1, IfEvent.Op2, IfEvent.Op3, IfEvent.Op4, IfEvent.Op5, IfEvent.Op10)
        p.ifSetEvents("component.trademain:other_offer", 0 until OFFER_SIZE, IfEvent.Op10)
        ClientScripts.interfaceInvInit(
            player = p,
            inv = p.inv,
            target = "component.tradeside:side_layer",
            objRowCount = 4,
            objColCount = 7,
            op1 = "Offer<col=ff9040>",
            op2 = "Offer-5<col=ff9040>",
            op3 = "Offer-10<col=ff9040>",
            op4 = "Offer-All<col=ff9040>",
            op5 = "Offer-X<col=ff9040>",
        )
        p.ifSetEvents("component.tradeside:side_layer", 0 until p.inv.size, IfEvent.Op1, IfEvent.Op2, IfEvent.Op3, IfEvent.Op4, IfEvent.Op5, IfEvent.Op10)
    }

    private fun openConfirm(trade: Trade, p: Player) {
        val other = trade.other(p)
        p.ifOpenMainSidePair("interface.tradeconfirm", "interface.tradeside", -1, -1, eventBus)
        p.runClientScript(
            CONFIRM_INIT.asRSCM(RSCMType.CLIENTSCRIPT),
            "component.tradeconfirm:title".asRSCM(RSCMType.COMPONENT),
            "component.tradeconfirm:your_offer".asRSCM(RSCMType.COMPONENT),
            "component.tradeconfirm:other_offer".asRSCM(RSCMType.COMPONENT),
            "component.tradeconfirm:other_flashers".asRSCM(RSCMType.COMPONENT),
            "component.tradeconfirm:removal_warning".asRSCM(RSCMType.COMPONENT),
        )
        p.ifSetText("component.tradeconfirm:tradeopponent", "Trading with:<br>${other.displayName}")
        ClientScripts.interfaceInvInit(player = p, inv = p.inv, target = "component.tradeside:side_layer", objRowCount = 4, objColCount = 7)
    }

    private suspend fun ProtectedAccess.offer(slot: Int, op: IfButtonOp, clientObj: ItemServerType?) {
        val trade = trades[player] ?: return
        if (trade.confirm) return
        val item = player.inv[slot] ?: return
        if (clientObj == null || !clientObj.isAssociatedWith(item)) return
        val type = ServerCacheManager.getItem(item.id) ?: return
        if (!type.tradeable && !type.stockmarket) {
            mes("You can't trade this item.")
            return
        }
        val amount = amount(op) ?: return
        if (trades[player] !== trade || trade.confirm || player.inv[slot]?.id != item.id) return
        val moved = TradeMoves.move(InvSlots(player.inv), slot, item.id, amount, InvSlots(player.offerInv()), STACKING)
        if (moved > 0) changed(trade)
    }

    private suspend fun ProtectedAccess.remove(slot: Int, op: IfButtonOp, clientObj: ItemServerType?) {
        val trade = trades[player] ?: return
        if (trade.confirm) return
        val offer = player.offerInv()
        val item = offer[slot] ?: return
        if (clientObj == null || !clientObj.isAssociatedWith(item)) return
        val amount = amount(op) ?: return
        if (trades[player] !== trade || trade.confirm || offer[slot]?.id != item.id) return
        val moved = TradeMoves.move(InvSlots(offer), slot, item.id, amount, InvSlots(player.inv), STACKING)
        if (moved <= 0) return
        VarPlayerIntMapSetter.set(player, "varp.traderemoved", 1)
        VarPlayerIntMapSetter.set(trade.other(player), "varp.traderemoved_other", 1)
        changed(trade)
    }

    private suspend fun ProtectedAccess.amount(op: IfButtonOp): Int? =
        when (op) {
            IfButtonOp.Op1 -> 1
            IfButtonOp.Op2 -> 5
            IfButtonOp.Op3 -> 10
            IfButtonOp.Op4 -> Int.MAX_VALUE
            IfButtonOp.Op5 -> countDialog().takeIf { it > 0 }
            else -> null
        }

    private fun changed(trade: Trade) {
        trade.accepted.clear()
        refresh(trade)
    }

    private fun refresh(trade: Trade) {
        for (p in trade.both) {
            val other = trade.other(p)
            sendOtherOffer(p, other.offerInv())
            if (trade.confirm) continue
            val free = TradeMoves.freeSlots(InvSlots(other.inv))
            p.ifSetText("component.trademain:free_space_text", "${other.displayName} has $free free inventory slot${if (free == 1) "" else "s"}.")
            p.ifSetText("component.trademain:status", status(trade, p))
        }
    }

    private fun status(trade: Trade, p: Player): String =
        when {
            trade.other(p) in trade.accepted -> "Other player has accepted."
            p in trade.accepted -> "Waiting for other player..."
            else -> ""
        }

    private fun accept(player: Player, confirm: Boolean) {
        val trade = trades[player] ?: return
        if (trade.confirm != confirm) return
        trade.accepted += player
        if (trade.accepted.size < 2) {
            if (confirm) {
                for (p in trade.both) p.ifSetText("component.tradeconfirm:title", status(trade, p).ifEmpty { "Are you sure you want to make this trade?" })
            } else {
                refresh(trade)
            }
            return
        }
        if (!confirm) {
            trade.accepted.clear()
            trade.confirm = true
            trade.switching = true
            for (p in trade.both) openConfirm(trade, p)
            trade.switching = false
            refresh(trade)
            return
        }
        val (a, b) = trade.a to trade.b
        val result = TradeMoves.complete(InvSlots(a.inv), InvSlots(a.offerInv()), InvSlots(b.inv), InvSlots(b.offerInv()), STACKING)
        when (result) {
            TradeResult.Done -> {
                finish(trade)
                for (p in trade.both) p.mes("Accepted trade.")
            }
            TradeResult.FirstFull, TradeResult.SecondFull -> {
                val full = if (result == TradeResult.FirstFull) a else b
                full.mes("You don't have enough inventory space for this trade.")
                trade.other(full).mes("Other player doesn't have enough inventory space for this trade.")
                end(trade)
            }
        }
    }

    private fun decline(player: Player) {
        val trade = trades[player] ?: return
        trade.other(player).mes("Other player declined trade.")
        end(trade)
    }

    private fun closed(player: Player) {
        val trade = trades[player] ?: return
        if (trade.switching) return
        trade.other(player).mes("Other player declined trade.")
        end(trade)
    }

    /** Ends [trade] with both offers handed back to their owners. */
    private fun end(trade: Trade) {
        for (p in trade.both) {
            val offer = InvSlots(p.offerInv())
            val left = TradeMoves.giveBack(offer, InvSlots(p.inv), STACKING)
            for ((i, item) in left.withIndex()) offer[i] = item
        }
        finish(trade)
    }

    private fun finish(trade: Trade) {
        trades.remove(trade.a)
        trades.remove(trade.b)
        for (p in trade.both) {
            p.stopInvTransmit(p.offerInv())
            p.ifClose(eventBus)
        }
    }

    private fun Player.returnLeftOffer() {
        val offer = offerInv()
        if (offer.isEmpty()) return
        val slots = InvSlots(offer)
        val left = TradeMoves.giveBack(slots, InvSlots(inv), STACKING)
        for ((i, item) in left.withIndex()) slots[i] = item
        if (left.isEmpty()) mes("The items from your last trade have been returned to your inventory.")
    }

    private fun sendOtherOffer(p: Player, offer: Inventory) {
        val provider = UpdateInvFull.ObjectProvider { slot ->
            val obj = offer.objs.getOrNull(slot)
            if (obj == null) InventoryObject.NULL else InventoryObject(slot, obj.id, obj.count)
        }
        p.client.write(UpdateInvFull(-(1234 + offer.type.id), offer.type.id + INV_OTHER, offer.size, provider))
    }

    private fun Player.offerInv(): Inventory = invMap.getOrPut(OFFER_INV)

    private class Trade(val a: Player, val b: Player) {
        val both = listOf(a, b)
        val accepted = HashSet<Player>()
        var confirm = false
        var switching = false

        fun other(p: Player): Player = if (p === a) b else a
    }

    private class Request(val target: Player, val at: Int)

    @OptIn(UncheckedType::class)
    private class InvSlots(private val inv: Inventory) : Slots {
        override val size: Int
            get() = inv.size

        override fun get(slot: Int): Item? = inv[slot]?.let { Item(it.id, it.count, it.vars) }

        override fun set(slot: Int, item: Item?) {
            inv[slot] = item?.let { InvObj(it.id, it.count, it.vars) }
        }
    }

    private companion object {
        const val OFFER_INV = "inv.tradeoffer"
        const val OFFER_SIZE = 28
        const val INV_OTHER = 32768
        const val REQUEST_TICKS = 100
        const val MAIN_INIT = "clientscript.[clientscript,trade_main_init]"
        const val CONFIRM_INIT = "clientscript.[clientscript,trade_confirm_init]"
        const val PARTNER_SET = "clientscript.[clientscript,trade_partner_set]"
        val STACKING = Stacking { ServerCacheManager.getItem(it)?.isStackable == true }
    }
}
