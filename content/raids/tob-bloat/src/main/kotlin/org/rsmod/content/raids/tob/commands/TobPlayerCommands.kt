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
}
