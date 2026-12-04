package org.rsmod.api.specials.scripts

import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import kotlin.math.min
import org.rsmod.api.config.constants
import org.rsmod.api.player.ring
import org.rsmod.api.player.vars.boolVarBit
import org.rsmod.api.player.vars.intVarp
import org.rsmod.api.script.onPlayerLogin
import org.rsmod.api.script.onPlayerSoftTimer
import org.rsmod.api.script.onEvent
import org.rsmod.api.player.events.interact.HeldEquipEvents
import dev.openrune.util.Wearpos
import org.rsmod.game.entity.Player
import org.rsmod.game.inv.isAnyType
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * Special attack energy regenerates 10% every 50 ticks, or every 25 ticks while a Lightbearer is worn - counted only
 * while you're below 100% (at 100% the count stays at zero, and starts when you next spend). Putting a Lightbearer on
 * or taking it off starts the count over, except that a restore due on the tick of the swap still comes first (the
 * Verzik sim's order: regen, then ring swap), and with 15 ticks or fewer left the count carries on (the owner).
 */
public class SpecialEnergyScript() : PluginScript() {
    private val Player.newAccount by boolVarBit("varbit.new_player_account")
    private var Player.specialAttackEnergy by intVarp("varp.sa_energy")

    override fun ScriptContext.startup() {
        onPlayerLogin { player.initRegenTimer() }
        onPlayerSoftTimer(WATCH) { player.watch() }
        onPlayerSoftTimer(REGEN) { player.specRegen() }
        onEvent<HeldEquipEvents.WearposChange> { if (wearpos == Wearpos.Ring) player.ringChanged() }
    }

    private fun Player.ringChanged() {
        if (!counting()) return
        val left = softTimerMap.remainingCycles(REGEN, currentMapClock)
        if (left in 1..SWAP_KEEPS_WITHIN) return
        if (left <= 0) specRegen()
        if (specialAttackEnergy < constants.sa_max_energy) softTimer(REGEN, interval())
    }

    private fun Player.initRegenTimer() {
        if (newAccount) {
            specialAttackEnergy = constants.sa_max_energy
        }
        clearSoftTimer(REGEN)
        softTimer(WATCH, 1)
    }

    /** Each tick: the count starts once you're under 100%, and stops (back to zero) when you're full again. */
    private fun Player.watch() {
        softTimer(WATCH, 1)
        val full = specialAttackEnergy >= constants.sa_max_energy
        if (!full && !counting()) softTimer(REGEN, interval())
        if (full && counting()) clearSoftTimer(REGEN)
    }

    @OptIn(org.rsmod.annotations.InternalApi::class)
    private fun Player.counting(): Boolean = softTimerMap[REGEN.asRSCM(RSCMType.TIMER).toShort()] != null

    private fun Player.specRegen() {
        specialAttackEnergy = min(constants.sa_max_energy, specialAttackEnergy + 100)
        if (specialAttackEnergy < constants.sa_max_energy) softTimer(REGEN, interval()) else clearSoftTimer(REGEN)
    }

    private fun Player.interval(): Int = if (ring.isLightbearer()) LIGHTBEARER_REGEN_INTERVAL else constants.spec_regen_interval

    private fun org.rsmod.game.inv.InvObj?.isLightbearer(): Boolean = isAnyType(LIGHTBEARER, BR_LIGHTBEARER)

    private companion object {
        const val REGEN = "timer.spec_regen"
        const val WATCH = "timer.spec_regen_watch"
        const val SWAP_KEEPS_WITHIN = 15
        const val LIGHTBEARER_REGEN_INTERVAL = constants.spec_regen_interval / 2
        const val LIGHTBEARER = "obj.lightbearer"
        const val BR_LIGHTBEARER = "obj.br_lightbearer"
    }
}
