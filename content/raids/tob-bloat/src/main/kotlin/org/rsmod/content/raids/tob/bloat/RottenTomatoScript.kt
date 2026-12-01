package org.rsmod.content.raids.tob.bloat

import jakarta.inject.Inject
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.script.onOpHeld1
import org.rsmod.api.script.onOpHeld2
import org.rsmod.api.script.onOpHeld3
import org.rsmod.api.script.onOpHeld4
import org.rsmod.api.script.onOpHeld5
import org.rsmod.api.player.PracticeSettings
import org.rsmod.content.raids.tob.solo.MaidenSolo
import org.rsmod.content.raids.tob.solo.NyloSolo
import org.rsmod.content.raids.tob.solo.SoloRaids
import org.rsmod.content.raids.tob.solo.SoloRoom
import org.rsmod.content.raids.tob.solo.SoteSolo
import org.rsmod.content.raids.tob.solo.TobRoom
import org.rsmod.content.raids.tob.solo.VerzikSolo
import org.rsmod.content.raids.tob.solo.XarpusSolo
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * The rotten tomato. Practice: a boss, then where in its fight to start (the room is built first if you're elsewhere).
 * Maiden's freeze practice restarts her room with the next crab set armed; every other start puts the party at that
 * point of the fight after a 3-2-1. Reset runs the room's last practice start again. Gear (in the menu), Prepot, player
 * deaths and Return to lobby are the potato's own.
 */
class RottenTomatoScript @Inject constructor(private val solo: SoloRaids) : PluginScript() {
    override fun ScriptContext.startup() {
        onOpHeld1(TOMATO) { if (alone()) practice() }
        onOpHeld2(TOMATO) { if (alone()) reset() }
        onOpHeld3(TOMATO) { if (alone()) solo.prePot?.invoke(this) ?: mes("Pre-potting isn't ready yet.") }
        onOpHeld4(TOMATO) {
            if (!alone()) return@onOpHeld4
            PracticeSettings.toggleNoDeaths(player)
            mes("Player deaths: ${if (PracticeSettings.noDeaths(player)) "<col=ff0000>off</col>" else "<col=00ff00>on</col>"}.")
        }
        onOpHeld5(TOMATO) { solo.returnToLobby?.invoke(this) }
    }

    /** Tomato practice is solo only for now: true, or tells a party member why not. */
    private fun ProtectedAccess.alone(): Boolean {
        if (solo.partyOf?.invoke(player) == null) return true
        mes("Tomato practice is solo only for now: leave your party to use it.")
        return false
    }

    private fun ProtectedAccess.reset() {
        val room = solo.byOwner[player.username]?.takeIf { it.contains(player.coords) }
        val again = room?.practice ?: return mes("There's no practice to reset: pick one from the tomato's Practice first.")
        again(this)
    }

    private suspend fun ProtectedAccess.practice() {
        when (menu("Theatre practice", MAIDEN, NYLOCAS, SOTETSEG, XARPUS, VERZIK, "Gear", "Cancel")) {
            0 -> maiden()
            1 -> if (menu(NYLOCAS, "Boss spawn", "Back") == 0) remember(room<NyloSolo>(TobRoom.NYLOCAS)) { a -> practiceBossSpawn(a) } else practice()
            2 -> if (menu(SOTETSEG, "Maze", "Back") == 0) remember(room<SoteSolo>(TobRoom.SOTETSEG)) { a -> practiceMaze(a) } else practice()
            3 ->
                when (menu(XARPUS, "Phase 2", "Phase 3", "Back")) {
                    0 -> remember(room<XarpusSolo>(TobRoom.XARPUS)) { a -> practicePhase2(a) }
                    1 -> remember(room<XarpusSolo>(TobRoom.XARPUS)) { a -> practicePhase3(a) }
                    else -> practice()
                }
            4 ->
                when (menu("$VERZIK: choose phase", "Phase 2", "Phase 3", "Back")) {
                    0 -> remember(room<VerzikSolo>(TobRoom.VERZIK)) { a -> practicePhase(a, 2) }
                    1 -> remember(room<VerzikSolo>(TobRoom.VERZIK)) { a -> practicePhase(a, 3) }
                    else -> practice()
                }
            5 -> {
                ifClose()
                solo.gearStand?.invoke(this) ?: mes("The supplies aren't ready yet.")
            }
            else -> ifClose()
        }
    }

    private suspend fun ProtectedAccess.maiden() {
        when (menu(MAIDEN, "Solo freeze practice", "Dinh's practice", "Back")) {
            0 -> {
                val scale = menu("Freeze practice: which scale?", "Solo (2 crabs a set)", "Duo (4 crabs a set)", "Trio (6 crabs a set)", "4s (8 crabs a set, a bot freezes the other side)", "Back")
                if (scale !in 0..3) return maiden()
                val bot =
                    if (scale < 3) {
                        emptySet()
                    } else {
                        when (menu("4s: which crabs do you freeze?", "N1 and S2 (a bot freezes S1, N2, 3s and 4s)", "S1, N2, 3s and 4s (a bot freezes N1 and S2)", "Back")) {
                            0 -> MaidenSolo.BOT_FREEZES_FOR_N1_S2
                            1 -> MaidenSolo.BOT_FREEZES_FOR_S1_N2
                            else -> return maiden()
                        }
                    }
                remember(room<MaidenSolo>(TobRoom.MAIDEN)) { a ->
                    restart(a)
                    freezePractice(scale + 1, bot)
                    a.mes("Freeze practice: your next hit on the Maiden takes her to her next blood set, with ${2 * (scale + 1)} crabs.")
                }
            }
            1 -> {
                ifClose()
                mes("Dinh's practice isn't available yet.")
            }
            else -> practice()
        }
    }

    /** Runs a practice start now and keeps it for the tomato's Reset. */
    private fun <R : SoloRoom> ProtectedAccess.remember(room: R?, start: R.(ProtectedAccess) -> Unit) {
        if (room == null) return
        val again = { a: ProtectedAccess -> room.start(a) }
        room.practice = again
        again(this)
    }

    /** The party leader's room of this kind, built first (from the lobby or another room) if they aren't in one. */
    private inline fun <reified R : SoloRoom> ProtectedAccess.room(kind: TobRoom): R? {
        ifClose()
        solo.byOwner[player.username]?.let { if (it is R && it.contains(player.coords)) return it }
        if (solo.byOwner.values.any { player in it.helpers }) {
            mes("Only your party's leader can choose a practice start.")
            return null
        }
        val travel = solo.travel ?: return null.also { mes("The Theatre isn't ready yet.") }
        travel(player, kind, this)
        return solo.byOwner[player.username] as? R
    }

    private companion object {
        const val TOMATO = "obj.rotten_tomato"
        const val MAIDEN = "The Maiden of Sugadinti"
        const val NYLOCAS = "Nylocas Vasilias"
        const val SOTETSEG = "Sotetseg"
        const val XARPUS = "Xarpus"
        const val VERZIK = "Verzik Vitur"
    }
}
