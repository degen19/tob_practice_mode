package org.rsmod.content.raids.tob.bloat

import jakarta.inject.Inject
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.script.onOpHeld1
import org.rsmod.content.raids.tob.solo.MaidenSolo
import org.rsmod.content.raids.tob.solo.NyloSolo
import org.rsmod.content.raids.tob.solo.SoloRaids
import org.rsmod.content.raids.tob.solo.SoloRoom
import org.rsmod.content.raids.tob.solo.TobRoom
import org.rsmod.content.raids.tob.solo.VerzikSolo
import org.rsmod.content.raids.tob.solo.XarpusSolo
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * The rotten tomato's Practice: a boss, then where in its fight to start. Maiden's freeze practice arms the room you're
 * in (or takes you to her); every other start puts the party straight into that point of the fight, in the room's own
 * copy (from anywhere else, the room is built first).
 */
class RottenTomatoScript @Inject constructor(private val solo: SoloRaids) : PluginScript() {
    override fun ScriptContext.startup() {
        onOpHeld1(TOMATO) { practice() }
    }

    private suspend fun ProtectedAccess.practice() {
        when (menu("Theatre practice", MAIDEN, NYLOCAS, XARPUS, VERZIK, "Cancel")) {
            0 -> maiden()
            1 -> if (menu(NYLOCAS, "Boss spawn", "Back") == 0) room<NyloSolo>(TobRoom.NYLOCAS)?.practiceBossSpawn(this) else practice()
            2 -> if (menu(XARPUS, "Phase 2", "Back") == 0) room<XarpusSolo>(TobRoom.XARPUS)?.practicePhase2(this) else practice()
            3 ->
                when (menu("$VERZIK: choose phase", "Phase 2", "Phase 3", "Back")) {
                    0 -> room<VerzikSolo>(TobRoom.VERZIK)?.practicePhase(this, 2)
                    1 -> room<VerzikSolo>(TobRoom.VERZIK)?.practicePhase(this, 3)
                    else -> practice()
                }
            else -> ifClose()
        }
    }

    private suspend fun ProtectedAccess.maiden() {
        when (menu(MAIDEN, "Solo freeze practice", "Dinh's practice", "Back")) {
            0 -> {
                val scale = menu("Freeze practice: which scale?", "Solo (2 crabs a set)", "Duo (4 crabs a set)", "Trio (6 crabs a set)", "Back")
                if (scale !in 0..2) return maiden()
                val room = room<MaidenSolo>(TobRoom.MAIDEN) ?: return
                room.freezePractice(scale + 1)
                mes("Freeze practice: your next hit on the Maiden takes her to her next blood set, with ${2 * (scale + 1)} crabs.")
            }
            1 -> {
                ifClose()
                mes("Dinh's practice isn't available yet.")
            }
            else -> practice()
        }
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
        const val XARPUS = "Xarpus"
        const val VERZIK = "Verzik Vitur"
    }
}
