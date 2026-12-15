package org.rsmod.content.raids.tob.solo

/** The lobby's view of the bots' Maiden procedure, wired by the bot module where there is one (none on the player-only build). */
object MaidenProcedureSwitch {
    @Volatile var current: () -> String? = { null }
    @Volatile var clear: () -> Unit = {}

    fun code(): String? = current()

    fun reset() = clear()
}
