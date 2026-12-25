package org.rsmod.content.raids.tob.commands

import org.rsmod.api.player.vars.boolVarBit
import org.rsmod.api.player.vars.intVarBit
import org.rsmod.game.entity.Player

/** The players trying early features before everyone gets them (the owner's list, 5 Dec). */
object TobWhitelist {
    private val NAMES = setOf("tm 19", "admin 19", "farlingleaks", "pog stack", "goan")

    fun contains(player: Player): Boolean =
        normalise(player.displayName) in NAMES || normalise(player.username) in NAMES

    private fun normalise(name: String): String = name.lowercase().replace('_', ' ').replace(' ', ' ').trim()
}

/** Bloat's walk counter over his head (`::tick counters`), whitelisted players only. */
var Player.tickCounters by boolVarBit("varbit.tob_tick_counters")

fun Player.seesTickCounters(): Boolean = tickCounters && TobWhitelist.contains(this)

/** The walk tick (the counter over him) Bloat turns on, and the one he goes down on, for a whitelisted player's rooms (0: unset). */
var Player.bloatTurnAt by intVarBit("varbit.tob_bloat_turn_at")
var Player.bloatDownAt by intVarBit("varbit.tob_bloat_down_at")

/** The tick of P3 Verzik enrages on (her tornado's first), for a whitelisted player's rooms (0: at 20%). */
var Player.verzikEnrageAt by intVarBit("varbit.tob_verzik_enrage_at")

/** What [Player] has set for Bloat, or null when nothing is. */
fun Player.bloatDetails(): String? {
    if (bloatTurnAt == 0 && bloatDownAt == 0) return null
    val turn = if (bloatTurnAt > 0) "turns on $bloatTurnAt" else "turns as the game rolls it"
    val down = if (bloatDownAt > 0) "goes down on $bloatDownAt" else "goes down as the game rolls it"
    return "Bloat: $turn, $down."
}
