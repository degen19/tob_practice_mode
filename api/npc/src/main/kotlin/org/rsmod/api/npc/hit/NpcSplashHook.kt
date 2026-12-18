package org.rsmod.api.npc.hit

import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player

/**
 * Told of every spell that splashes on an npc, on the tick it's cast: [attackSpeed] is the caster's attack delay for
 * that cast (5 for a barrage). Bind with `addSetBinding<NpcSplashHook>`.
 */
public fun interface NpcSplashHook {
    public fun splashed(npc: Npc, source: Player, attackSpeed: Int)
}
