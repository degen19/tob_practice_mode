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
 * The rotten potato: the practice switches ([PracticeSettings]) on its right-click. Settings starts with Prepot (the
 * lobby gear rack's pre-pot, for you alone) and lists the switches (deaths,
 * NPC hitpoints, supplies, infinite prayer, always max hit, infinite special attack, Nylo wave numbers and death
 * indicators, and five-crab Verzik waves) and stays open while you flip
 * them; Toggle deaths flips that straight away (any time, mid-fight too). Gear opens the supplies, mode switch included
 * (the lobby's gear stand has them without it: the mode is Mr. Mordaut's).
 * Restart room puts you back outside the barrier with the room as it was (Verzik: in the middle before P1, the
 * Dawnbringer on the floor). Return to lobby leaves the room (or the bot team you're watching).
 */
class RottenPotatoScript @Inject constructor(private val solo: SoloRaids) : PluginScript() {
    override fun ScriptContext.startup() {
        onOpHeld1(POTATO) { settings() }
        onOpHeld2(POTATO) { toggleDeaths() }
        onOpHeld3(POTATO) { solo.supplies?.invoke(this) ?: mes("The supplies aren't ready yet.") }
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
                    "Prepot: 121 Hitpoints and the pre-raid boosts",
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
                    solo.prePot?.invoke(this) ?: mes("Pre-potting isn't ready yet.")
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

    private fun ProtectedAccess.toggleDeaths() {
        PracticeSettings.noDeaths = !PracticeSettings.noDeaths
        mes("Player deaths: ${if (PracticeSettings.noDeaths) "off - you take the hits but stay on at least 1 HP" else "on"}.")
    }

    private companion object {
        const val POTATO = "obj.rotten_potato"
    }
}
