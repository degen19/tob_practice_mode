package org.rsmod.api.player.interact

import org.rsmod.api.registry.region.RegionRegistry
import org.rsmod.map.CoordGrid
import dev.openrune.types.ItemServerType
import org.rsmod.api.player.hook.GroundItemDropParams
import org.rsmod.game.type.uncert

internal object PlayerDropTimers {
    const val TRADEABLE_REVEAL: Int = 100
    const val DESPAWN: Int = 300
    const val CLUE_DESPAWN: Int = 6100
    const val INSTANCE_DESPAWN: Int = 3000
    const val NEVER_REVEAL: Int = Int.MAX_VALUE

    fun resolve(type: ItemServerType, coords: CoordGrid): GroundItemDropParams {
        val uncert = uncert(type)
        val despawn = if (RegionRegistry.inWorkingArea(coords)) INSTANCE_DESPAWN else DESPAWN
        return when {
            isClueItem(uncert) -> GroundItemDropParams(maxOf(CLUE_DESPAWN, despawn), NEVER_REVEAL)
            uncert.stockmarket -> GroundItemDropParams(despawn, TRADEABLE_REVEAL)
            else -> GroundItemDropParams(despawn, NEVER_REVEAL)
        }
    }

    private val clueScrollName =
        Regex("(Clue|Challenge) scroll \\((beginner|easy|medium|hard|elite|master)\\)")

    private fun isClueItem(type: ItemServerType): Boolean =
        type.name == "Mimic" || clueScrollName.matches(type.name)
}
