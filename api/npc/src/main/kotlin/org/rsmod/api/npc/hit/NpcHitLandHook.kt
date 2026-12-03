package org.rsmod.api.npc.hit

import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.hit.Hit
import org.rsmod.game.hit.HitType

/**
 * Changes a hit's damage on the tick it lands, before it comes off the npc's hitpoints. For rules that
 * depend on the npc's state when the hit lands rather than when it was queued (e.g. Pestilent Bloat
 * halving damage except while he is down). Returns the damage to deal.
 */
public fun interface NpcHitLandHook {
    public fun land(npc: Npc, hit: Hit): Int

    /** Whether [hit] heals the npc instead of hurting it (it shows as a heal hitsplat). */
    public fun heals(npc: Npc, hit: Hit): Boolean = false

    /** Whether [player]'s attack of [type] on [npc] gives no combat experience (it can't hurt it, as the npc stands now). */
    public fun blocksXp(npc: Npc, player: Player, type: HitType): Boolean = false

    /** Whether hits on [npc] land without a hitsplat or health bar (it's hidden from the players). */
    public fun hidesSplats(npc: Npc): Boolean = false
}
