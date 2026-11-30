package org.rsmod.content.raids.tob.lobby

import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM
import dev.openrune.rscm.RSCMType
import org.rsmod.annotations.InternalApi
import org.rsmod.api.player.stat.XpSource
import org.rsmod.api.player.stat.statAdvance
import org.rsmod.api.script.onPlayerLogin
import org.rsmod.game.entity.Player
import org.rsmod.game.stat.PlayerSkillXPTable
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/** Everyone plays the Theatre maxed: any stat under 99 is raised to it at login (boosts and higher xp are left alone). */
class MaxStatsScript : PluginScript() {
    override fun ScriptContext.startup() {
        onPlayerLogin { player.maxStats() }
    }

    @OptIn(InternalApi::class)
    private fun Player.maxStats() {
        val xp = PlayerSkillXPTable.getXPFromLevel(MAX_LEVEL)
        for (type in ServerCacheManager.getStats().values) {
            val stat = RSCM.getReverseMapping(RSCMType.STAT, type.id)
            val missing = xp - statMap.getXP(stat)
            if (missing <= 0) continue
            if (statMap.getCurrentLevel(stat) < MAX_LEVEL) statMap.setCurrentLevel(stat, MAX_LEVEL.toByte())
            statAdvance(stat, missing.toDouble(), rate = 1.0, source = XpSource.Manual)
        }
    }

    private companion object {
        const val MAX_LEVEL = 99
    }
}
