package org.rsmod.content.raids.tob.solo

import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.types.varp.baseVar
import dev.openrune.types.varp.bits
import net.rsprot.protocol.game.outgoing.camera.CamTargetV4
import org.rsmod.annotations.InternalApi
import org.rsmod.api.player.output.Camera
import org.rsmod.api.player.output.MiscOutput
import org.rsmod.api.player.output.runClientScript
import org.rsmod.api.player.output.UpdateInventory
import org.rsmod.api.player.output.UpdateStat
import org.rsmod.api.player.output.VarpSync
import org.rsmod.api.player.output.mes
import org.rsmod.game.entity.Player
import org.rsmod.utils.bits.withBits

/**
 * A spectator seeing the raid through one party member's eyes (their orb, top left): the camera follows them, and the
 * spectator's own tabs show theirs - inventory, worn items, spellbook, active prayers, Hitpoints and Prayer - as they
 * change. Only the spectator's client is told: nothing of theirs (or the watched player's) is changed on the server,
 * and it all goes back to the spectator's own when they stop.
 */
object SpectatorPov {
    private class View(val target: Player) {
        val sent = HashMap<String, Int>()
        var arrowUntil = -1
        var botCursor = false
    }

    private val views = java.util.WeakHashMap<Player, View>()

    /** Ticks a bot's click on something in the world keeps the hint arrow on it. */
    private const val ARROW_TICKS = 2

    init {
        BotClickFeed.listener = { bot, click -> for ((s, v) in views.entries.toList()) if (v.target === bot && s.isSlotAssigned) show(s, v, click) }
    }

    /**
     * A watched bot's click, for the spectator: a button (inventory slot, spell, prayer) gets the cross gliding onto it
     * and its red flash; an npc, player or tile gets a hint arrow over it for a moment; both put what it does beside the
     * cross.
     */
    private fun show(spectator: Player, view: View, click: BotClickFeed.Click) {
        view.botCursor = true
        when (click) {
            is BotClickFeed.Button -> spectator.runClientScript(CURSOR.asRSCM(RSCMType.CLIENTSCRIPT), click.component, click.slot, click.label)
            is BotClickFeed.OnNpc -> {
                MiscOutput.hintArrowNpc(spectator, click.npc.slotId)
                label(spectator, click.label)
                view.arrowUntil = clock(spectator) + ARROW_TICKS
            }
            is BotClickFeed.OnPlayer -> label(spectator, click.label)
            is BotClickFeed.OnTile -> {
                MiscOutput.hintArrowTile(spectator, click.tile, 0)
                label(spectator, click.label)
                view.arrowUntil = clock(spectator) + ARROW_TICKS
            }
        }
    }

    private fun label(spectator: Player, text: String) = spectator.runClientScript(CURSOR.asRSCM(RSCMType.CLIENTSCRIPT), -1, -1, text)

    private fun clock(p: Player): Int = p.currentMapClock

    fun watching(spectator: Player): Player? = views[spectator]?.target

    fun start(spectator: Player, target: Player) {
        stop(spectator)
        views[spectator] = View(target)
        Camera.camTarget(spectator, CamTargetV4.PlayerCamTarget(target.slotId))
        spectator.mes("You watch through ${target.displayName}'s eyes: your tabs show theirs. Click their orb again to look around on your own.")
    }

    /** Back to the spectator's own camera and tabs. */
    @OptIn(InternalApi::class)
    fun stop(spectator: Player) {
        val view = views.remove(spectator) ?: return
        if (!spectator.isSlotAssigned) return
        if (view.botCursor) spectator.runClientScript(CURSOR_CLEAR.asRSCM(RSCMType.CLIENTSCRIPT))
        if (view.arrowUntil >= 0) MiscOutput.hintArrowReset(spectator)
        Camera.camTarget(spectator, CamTargetV4.PlayerCamTarget(spectator.slotId))
        UpdateInventory.updateInvFull(spectator, spectator.inv)
        UpdateInventory.updateInvFull(spectator, spectator.worn)
        for (stat in STATS) spectator.markStatUpdate(stat)
        for (varbit in VARBITS) {
            val type = ServerCacheManager.getVarbit(varbit.asRSCM(RSCMType.VARBIT)) ?: continue
            VarpSync.writeVarp(spectator, type.baseVar, spectator.vars[type.baseVar])
        }
    }

    /** Each tick: the camera kept on them, and anything of theirs that changed sent on. */
    @OptIn(InternalApi::class)
    fun tick(spectator: Player, party: List<Player>) {
        val view = views[spectator] ?: return
        val target = view.target
        if (!target.isSlotAssigned || target !in party) return stop(spectator)
        if (view.arrowUntil >= 0 && clock(spectator) >= view.arrowUntil) {
            view.arrowUntil = -1
            MiscOutput.hintArrowReset(spectator)
        }
        if (view.sent.put("cam", target.slotId) != target.slotId) Camera.camTarget(spectator, CamTargetV4.PlayerCamTarget(target.slotId))
        if (view.sent.put("inv", target.inv.objs.contentHashCode()) != target.inv.objs.contentHashCode()) UpdateInventory.updateInvFull(spectator, target.inv)
        if (view.sent.put("worn", target.worn.objs.contentHashCode()) != target.worn.objs.contentHashCode()) UpdateInventory.updateInvFull(spectator, target.worn)
        for (stat in STATS) {
            val level = target.statMap.getCurrentLevel(stat).toInt()
            if (view.sent.put(stat, level) == level) continue
            val type = ServerCacheManager.getStats(stat.asRSCM(RSCMType.STAT)) ?: continue
            UpdateStat.update(spectator, type, target.statMap.getXP(stat), level, level)
        }
        for (varbit in VARBITS) {
            val type = ServerCacheManager.getVarbit(varbit.asRSCM(RSCMType.VARBIT)) ?: continue
            val theirs = target.vars[type]
            if (view.sent.put(varbit, theirs) == theirs) continue
            VarpSync.writeVarp(spectator, type.baseVar, spectator.vars[type.baseVar].withBits(type.bits, theirs))
        }
    }

    private const val CURSOR = "clientscript.tob_pov_cursor"
    private const val CURSOR_CLEAR = "clientscript.tob_pov_cursor_clear"
    private val STATS = listOf("stat.hitpoints", "stat.prayer")
    private val VARBITS = listOf("varbit.spellbook", "varbit.prayer_allactive")
}
