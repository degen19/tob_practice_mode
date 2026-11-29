package org.rsmod.content.raids.tob.lobby

import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import jakarta.inject.Inject
import org.rsmod.api.combat.commons.magic.Spellbook
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.protect.ProtectedAccessLauncher
import org.rsmod.api.script.onOpNpc2
import org.rsmod.api.script.onOpNpc3
import org.rsmod.api.spells.autocast.MagicSpellbookManager
import org.rsmod.api.table.PotionRow
import org.rsmod.content.other.consumables.heart.HeartEffectService
import org.rsmod.content.other.consumables.heart.HeartType
import org.rsmod.content.other.consumables.potion.PotionEffectService
import org.rsmod.content.raids.tob.solo.SoloRaids
import org.rsmod.game.entity.Player
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * The lobby's gear rack beyond its Gear option (the supplies window, set by the supply chest): Spellbook, a choice of
 * spellbook as at a house's occult altar, and Pre-pot, which readies the whole party at once.
 */
class GearRack
@Inject
constructor(
    private val raids: SoloRaids,
    private val spellbooks: MagicSpellbookManager,
    private val potions: PotionEffectService,
    private val hearts: HeartEffectService,
    private val launcher: ProtectedAccessLauncher,
) : PluginScript() {
    private val beforeHeart: List<PotionRow> by lazy { BEFORE_HEART.map(::potion) }
    private val afterHeart: List<PotionRow> by lazy { AFTER_HEART.map(::potion) }

    override fun ScriptContext.startup() {
        onOpNpc2(TobLobby.GEAR) { spellbook() }
        onOpNpc3(TobLobby.GEAR) { prePot() }
    }

    private suspend fun ProtectedAccess.spellbook() {
        val book =
            choice5(
                "Standard",
                Spellbook.Standard,
                "Ancient",
                Spellbook.Ancients,
                "Lunar",
                Spellbook.Lunars,
                "Arceuus",
                Spellbook.Arceuus,
                "Cancel",
                null,
                title = "Select a spellbook",
            ) ?: return
        spellbooks.setSpellbook(player, book)
        mes("Your spellbook is now ${book.label}.")
    }

    /**
     * Everyone in the party (or just you): Hitpoints to 121, then a menaphite remedy, divine ranging, divine super
     * combat, saturated heart, stamina and extended anti-venom+, in that order, each with its real effect. Hitpoints
     * go to 121 again at the end, after the divines' damage.
     */
    private fun ProtectedAccess.prePot() {
        val party = raids.partyOf?.invoke(player) ?: listOf(player)
        for (member in party) {
            if (member === player) {
                ready(this)
                continue
            }
            val started = launcher.launch(member) { ready(this) }
            if (!started) mes("${member.displayName} was busy, so wasn't pre-potted.")
        }
    }

    private fun ready(access: ProtectedAccess) {
        val player = access.player
        setHitpoints(player)
        for (row in beforeHeart) potions.apply(access, row.effect)
        hearts.activate(access, HeartType.Saturated)
        for (row in afterHeart) potions.apply(access, row.effect)
        setHitpoints(player)
        player.mes("You're pre-potted: 121 Hitpoints, and a menaphite remedy, divine ranging, divine super combat, saturated heart, stamina and extended anti-venom+.")
    }

    private fun potion(obj: String): PotionRow {
        val id = obj.asRSCM(RSCMType.OBJ)
        return PotionRow.all().first { row -> row.items.any { it.id == id } }
    }

    private fun setHitpoints(player: Player) {
        player.statMap.setCurrentLevel(HITPOINTS, PRE_POT_HITPOINTS.toByte())
    }

    private val Spellbook.label: String
        get() =
            when (this) {
                Spellbook.Standard -> "Standard"
                Spellbook.Ancients -> "Ancient"
                Spellbook.Lunars -> "Lunar"
                Spellbook.Arceuus -> "Arceuus"
            }

    private companion object {
        const val HITPOINTS = "stat.hitpoints"
        const val PRE_POT_HITPOINTS = 121
        val BEFORE_HEART = listOf("obj.4dosestatrenewal", "obj.4dosedivinerange", "obj.4dosedivinecombat")
        val AFTER_HEART = listOf("obj.4dosestamina", "obj.extended_antivenom+4")
    }
}
