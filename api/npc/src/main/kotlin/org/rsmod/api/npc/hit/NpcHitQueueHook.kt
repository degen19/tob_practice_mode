package org.rsmod.api.npc.hit

import org.rsmod.game.entity.Npc
import org.rsmod.game.hit.HitBuilder

/**
 * Told of every hit queued on an npc once its damage is settled (immunity and flat armour applied): the damage the
 * attacker's XP drop counts, on the tick the attack is thrown. Bind with `addSetBinding<NpcHitQueueHook>`.
 */
public fun interface NpcHitQueueHook {
    public fun queued(npc: Npc, hit: HitBuilder)
}
