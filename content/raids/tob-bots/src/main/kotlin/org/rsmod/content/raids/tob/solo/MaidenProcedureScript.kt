package org.rsmod.content.raids.tob.solo

import org.rsmod.api.player.output.mes
import org.rsmod.api.script.onCommand
import org.rsmod.content.raids.tob.commands.TobWhitelist
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/** `::maidenplan <code>`: the team builder's specs-only Maiden plan for the next bot Maidens (whitelist, bots on). */
class MaidenProcedureScript : PluginScript() {
    override fun ScriptContext.startup() {
        onCommand("maidenplan") {
            desc = "::maidenplan <code> - the bots play Maiden by your team builder plan (::maidenplan default undoes it)"
            requiredRights = null
            visibleTo = { TobBotsSwitch.enabled && TobWhitelist.contains(it) }
            cheat {
                if (!TobWhitelist.contains(player)) return@cheat player.mes("That isn't available yet.")
                if (TobBotsSwitch.refuse(player)) return@cheat
                val code = args.joinToString("").trim()
                when {
                    code.isEmpty() -> player.mes(MaidenProcedureOverride.code?.let { "Bot Maidens use your plan: $it" } ?: "Bot Maidens use the built-in procedure.")
                    code.equals("default", ignoreCase = true) -> {
                        MaidenProcedureOverride.active = null
                        MaidenProcedureOverride.code = null
                        player.mes("Bot Maidens are back on the built-in procedure.")
                    }
                    else ->
                        MaidenProcedure.parse(code).fold(
                            onSuccess = {
                                MaidenProcedureOverride.active = it
                                MaidenProcedureOverride.code = code
                                player.mes("The next bot Maidens use your plan (${it.seats.size} seat${if (it.seats.size == 1) "" else "s"}).")
                            },
                            onFailure = { player.mes("That code didn't read: ${it.message}") },
                        )
                }
            }
        }
    }
}
