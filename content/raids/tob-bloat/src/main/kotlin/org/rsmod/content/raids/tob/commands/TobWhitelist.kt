package org.rsmod.content.raids.tob.commands

import org.rsmod.api.player.vars.boolVarBit
import org.rsmod.game.entity.Player

/** The players trying early features before everyone gets them (the owner's list, 5 Dec). */
object TobWhitelist {
    private val NAMES = setOf("tm 19", "admin 19", "farlingleaks", "pog stack")

    fun contains(player: Player): Boolean =
        normalise(player.displayName) in NAMES || normalise(player.username) in NAMES

    private fun normalise(name: String): String = name.lowercase().replace('_', ' ').replace(' ', ' ').trim()
}

/** Bloat's walk counter over his head (`::tick counters`), whitelisted players only. */
var Player.tickCounters by boolVarBit("varbit.tob_tick_counters")

fun Player.seesTickCounters(): Boolean = tickCounters && TobWhitelist.contains(this)
