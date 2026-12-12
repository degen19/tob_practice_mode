package org.rsmod.content.raids.tob.commands

import org.rsmod.api.player.output.mes
import org.rsmod.api.script.onCommand
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/** `::commands` (every command you can use, with what it does) and the whitelist's `::tick counters`. */
class TobPlayerCommands : PluginScript() {
    override fun ScriptContext.startup() {
        val commands = cheatCommandMap
        onCommand("commands") {
            desc = "Lists every command you can use and what it does"
            requiredRights = null
            cheat {
                val usable = commands.commands.entries
                    .filter { (_, handler) -> handler.visibleTo?.invoke(player) == true }
                    .sortedBy { it.key }
                player.mes("Commands you can use (${usable.size}):")
                for ((name, handler) in usable) player.mes("::$name - ${handler.desc ?: ""}")
            }
        }
        onCommand("bloat") {
            desc = "::bloat turn X / ::bloat down X / ::bloat details - Bloat turns, or goes down, on walk tick X (0: as the game rolls it)"
            requiredRights = null
            visibleTo = TobWhitelist::contains
            invalidArgs = BLOAT_USAGE
            cheat {
                if (!TobWhitelist.contains(player)) return@cheat player.mes("That isn't available yet.")
                val what = args.getOrNull(0)?.lowercase()
                if (what == "details") return@cheat player.mes(player.bloatDetails() ?: "Bloat: nothing set; he turns and goes down as the game rolls it.")
                val at = args.getOrNull(1)?.toIntOrNull()
                if (what !in setOf("turn", "down") || at == null || at !in 0..BLOAT_TICK_MAX) return@cheat player.mes(BLOAT_USAGE)
                if (what == "turn") player.bloatTurnAt = at else player.bloatDownAt = at
                val verb = if (what == "turn") "turns" else "goes down"
                player.mes(if (at == 0) "Bloat $verb as the game rolls it again." else "Bloat $verb on walk tick $at, not before (from your next room or reset).")
            }
        }
        onCommand("tick") {
            desc = "::tick counters - Bloat's tick counter over his head while he walks, on or off"
            requiredRights = null
            visibleTo = TobWhitelist::contains
            invalidArgs = "Usage: ::tick counters"
            cheat {
                if (!TobWhitelist.contains(player)) return@cheat player.mes("That isn't available yet.")
                if (args.firstOrNull()?.lowercase() != "counters") return@cheat player.mes("Usage: ::tick counters")
                player.tickCounters = !player.tickCounters
                player.mes("Bloat's walking tick counter: ${if (player.tickCounters) "on" else "off"}.")
            }
        }
    }

    private companion object {
        const val BLOAT_TICK_MAX = 63
        const val BLOAT_USAGE = "Usage: ::bloat turn X, ::bloat down X (1-63, 0 to clear) or ::bloat details"
    }
}
