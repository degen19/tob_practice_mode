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
 * The rotten potato's right-click: Settings (your own practice switches, [PracticeSettings], listed and flipped in
 * place, after a More supplies line for the supplies list - spellbooks, restore, rooms, the Entry / Normal switch),
 * Prepot (the lobby gear rack's: the leader pre-pots the whole party), Gear (the tabbed supplies window), Restart room
 * (the leader's: the room as it was, the party back outside the barrier; Verzik: in the middle before P1, the
 * Dawnbringer on the floor) and Return to lobby (leaves the room, or the bot team you're watching).
 */
class RottenPotatoScript
@Inject
constructor(private val solo: SoloRaids, private val launcher: org.rsmod.api.player.protect.ProtectedAccessLauncher) : PluginScript() {
    override fun ScriptContext.startup() {
        onOpHeld1(POTATO) { settings() }
        onOpHeld2(POTATO) { solo.prePot?.invoke(this) ?: mes("Pre-potting isn't ready yet.") }
        onOpHeld3(POTATO) { solo.gearStand?.invoke(this) ?: mes("The supplies aren't ready yet.") }
        onOpHeld4(POTATO) { restartRoom() }
        onOpHeld5(POTATO) { solo.returnToLobby?.invoke(this) }
    }

    /**
     * Restart room: the party's leader only (or you on your own). The room starts over, and everyone in the party who
     * is in it goes back outside its barrier with the leader.
     */
    private fun ProtectedAccess.restartRoom() {
        if (solo.rewatch?.invoke(player) == true) return mes("A fresh trio heads in from outside.")
        val party = solo.partyOf?.invoke(player)
        if (party != null && party.first() !== player) return mes("Only ${party.first().displayName}, your party's leader, can restart the room.")
        val room = solo.forPlayer(player) ?: return mes("You can only restart a room from inside the Theatre.")
        val others = party.orEmpty().filter { it !== player && it.isSlotAssigned && room.contains(it.coords) }
        val leader = player
        // the party comes back with the restart, under its fade
        room.restart(this) {
            for (p in others) {
                if (!p.isSlotAssigned) continue
                val back = launcher.launch(p) { room.bringBack(this) }
                if (!back) leader.mes("${p.displayName} was busy, so stayed where they were.")
                p.mes("${leader.displayName} restarted ${room.id.label}.")
            }
        }
        mes("${room.id.label} restarted.")
    }

    /** Your own practice settings (nobody else's change); the list stays open as you flip things. Done closes it. */
    private suspend fun ProtectedAccess.settings() {
        val s = PracticeSettings
        while (true) {
            val choice =
                menu(
                    "Practice settings",
                    "More supplies: spellbooks, restore, rooms, Entry / Normal",
                    "Player deaths: ${onOff(!s.noDeaths(player))}",
                    "NPC hitpoints: ${if (s.infiniteHp(player)) "<col=00ff00>infinite</col>" else "normal"}",
                    "Supplies: ${if (s.infiniteSuppliesFor(player)) "<col=00ff00>infinite</col>" else "normal"}",
                    "Infinite prayer: ${onOff(s.infinitePrayer(player))}",
                    "Always max hit: ${onOff(s.alwaysMaxHitFor(player))}",
                    "Infinite special attack: ${onOff(s.infiniteSpecFor(player))}",
                    "Nylo wave numbers: ${onOff(s.nyloWaveLabels(player))}",
                    "Nylo death indicators: ${onOff(s.nyloDeathIndicators(player))}",
                    "Always max crabs in Verzik: ${onOff(s.maxVerzikCrabs(player))}",
                    "Always all crabs in Verzik: ${onOff(s.allVerzikCrabs(player))}",
                    "Done",
                )
            when (choice) {
                0 -> {
                    ifClose()
                    solo.supplies?.invoke(this) ?: mes("The supplies aren't ready yet.")
                    return
                }
                1 -> s.toggleNoDeaths(player)
                2 -> s.toggleInfiniteHp(player)
                3 -> s.toggleInfiniteSupplies(player)
                4 -> s.toggleInfinitePrayer(player)
                5 -> s.toggleAlwaysMaxHit(player)
                6 -> s.toggleInfiniteSpec(player)
                7 -> s.toggleNyloWaveLabels(player)
                8 -> s.toggleNyloDeathIndicators(player)
                9 -> s.toggleMaxVerzikCrabs(player)
                10 -> s.toggleAllVerzikCrabs(player)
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
