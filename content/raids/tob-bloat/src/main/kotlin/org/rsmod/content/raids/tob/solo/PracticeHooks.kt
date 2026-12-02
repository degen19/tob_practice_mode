package org.rsmod.content.raids.tob.solo

import jakarta.inject.Inject
import org.rsmod.api.death.PlayerDeathOverrideHook
import org.rsmod.api.npc.hit.NpcHitLandHook
import org.rsmod.api.player.PracticeSettings
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.PlayerList
import org.rsmod.game.hit.Hit

/** The rotten potato's infinite NPC hitpoints, for the hitter's own hits: the hitsplat shows the full hit, and what it takes off is put back first. */
class PracticeInfiniteHp @Inject constructor(private val players: PlayerList) : NpcHitLandHook {
    override fun land(npc: Npc, hit: Hit): Int {
        if (hit.damage <= 0 || !hit.isFromPlayer) return hit.damage
        val hitter = hit.resolvePlayerSource(players) ?: return hit.damage
        if (PracticeSettings.infiniteHp(hitter)) npc.hitpoints += hit.damage
        return hit.damage
    }
}

/** Deaths off: the hit still lands, and you stay on 1 hitpoint. */
class PracticeNoDeath @Inject constructor(private val raids: SoloRaids) : PlayerDeathOverrideHook {
    override suspend fun ProtectedAccess.override(): Boolean {
        if (!PracticeSettings.noDeaths(player) || player in raids.undying) return false
        player.statMap.setCurrentLevel("stat.hitpoints", 1.toByte())
        return true
    }
}
