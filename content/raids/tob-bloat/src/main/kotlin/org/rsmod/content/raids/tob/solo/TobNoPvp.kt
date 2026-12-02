package org.rsmod.content.raids.tob.solo

import jakarta.inject.Inject
import org.rsmod.api.death.PvPAttackValidateHook
import org.rsmod.api.death.PvPAttackValidateResult
import org.rsmod.game.entity.Player

/** The Theatre and its lobby aren't a PvP area: no attacking or casting on other players (or the bots). */
class TobNoPvp @Inject constructor(private val raids: SoloRaids) : PvPAttackValidateHook {
    override fun validate(attacker: Player, target: Player): PvPAttackValidateResult {
        val here = raids.inLobby(attacker) || raids.inLobby(target) || raids.around(attacker) != null || raids.around(target) != null
        return if (here) PvPAttackValidateResult.Deny("You can't attack players here.") else PvPAttackValidateResult.Pass
    }
}
