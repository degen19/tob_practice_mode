package org.rsmod.content.raids.tob.bloat

import jakarta.inject.Inject
import org.rsmod.api.player.PracticeSettings
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.script.onOpHeld1
import org.rsmod.api.script.onOpHeld2
import org.rsmod.api.script.onOpHeld3
import org.rsmod.api.script.onOpHeld4
import org.rsmod.api.script.onOpHeld5
import org.rsmod.content.raids.tob.solo.SoloRaids
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * The rotten potato's right-click: Settings (the practice switches, [PracticeSettings], listed and flipped in place,
 * after a More supplies line for the supplies list - spellbooks, restore, rooms, the Entry / Normal switch), Prepot
 * (the lobby gear rack's pre-pot, for you alone), Gear (the tabbed supplies window, on Gear), Restart room (back
 * outside the barrier with the room as it was; Verzik: in the middle before P1, the Dawnbringer on the floor) and
 * Return to lobby (leaves the room, or the bot team you're watching).
 */
class RottenPotatoScript @Inject constructor(private val solo: SoloRaids) : PluginScript() {
    override fun ScriptContext.startup() {
        onOpHeld1(POTATO) { settings() }
        onOpHeld2(POTATO) { solo.prePot?.invoke(this) ?: mes("Pre-potting isn't ready yet.") }
        onOpHeld3(POTATO) { solo.gearStand?.invoke(this) ?: mes("The supplies aren't ready yet.") }
        onOpHeld4(POTATO) {
            if (solo.rewatch?.invoke(player) == true) return@onOpHeld4 mes("A fresh trio heads in from outside.")
            val room = solo.forPlayer(player) ?: return@onOpHeld4 mes("You can only restart a room from inside the Theatre.")
            room.restart(this)
            mes("${room.id.label} restarted.")
        }
        onOpHeld5(POTATO) { solo.returnToLobby?.invoke(this) }
    }

    /** The settings list stays open as you flip things, showing each one's new state; Done closes it. */
    private suspend fun ProtectedAccess.settings() {
        val s = PracticeSettings
        while (true) {
            val choice =
                menu(
                    "Practice settings",
                    "More supplies: spellbooks, restore, rooms, Entry / Normal",
                    "Player deaths: ${onOff(!s.noDeaths)}",
                    "NPC hitpoints: ${if (s.infiniteHp) "<col=00ff00>infinite</col>" else "normal"}",
                    "Supplies: ${if (s.infiniteSupplies) "<col=00ff00>infinite</col>" else "normal"}",
                    "Infinite prayer: ${onOff(s.infinitePrayer)}",
                    "Always max hit: ${onOff(s.alwaysMaxHit)}",
                    "Infinite special attack: ${onOff(s.infiniteSpec)}",
                    "Nylo wave numbers: ${onOff(s.nyloWaveLabels)}",
                    "Nylo death indicators: ${onOff(s.nyloDeathIndicators)}",
                    "Always max crabs in Verzik: ${onOff(s.maxVerzikCrabs)}",
                    "Done",
                )
            when (choice) {
                0 -> {
                    ifClose()
                    solo.supplies?.invoke(this) ?: mes("The supplies aren't ready yet.")
                    return
                }
                1 -> s.noDeaths = !s.noDeaths
                2 -> s.infiniteHp = !s.infiniteHp
                3 -> s.infiniteSupplies = !s.infiniteSupplies
                4 -> s.infinitePrayer = !s.infinitePrayer
                5 -> s.alwaysMaxHit = !s.alwaysMaxHit
                6 -> s.infiniteSpec = !s.infiniteSpec
                7 -> s.nyloWaveLabels = !s.nyloWaveLabels
                8 -> s.nyloDeathIndicators = !s.nyloDeathIndicators
                9 -> s.maxVerzikCrabs = !s.maxVerzikCrabs
                else -> {
                    ifClose()
                    return
                }
            }
        }
    }

    private fun onOff(on: Boolean): String = if (on) "<col=00ff00>on</col>" else "<col=ff0000>off</col>"

    private companion object {
        const val POTATO = "obj.rotten_potato"
    }
}
