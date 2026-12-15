package org.rsmod.content.raids.tob.lobby

import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import jakarta.inject.Inject
import org.rsmod.api.combat.commons.magic.Spellbook
import org.rsmod.api.player.stat.stat
import org.rsmod.api.player.stat.statAdd
import org.rsmod.api.player.stat.statRestore
import org.rsmod.api.player.stat.statSub
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.protect.ProtectedAccessLauncher
import org.rsmod.api.script.onOpNpc2
import org.rsmod.api.script.onOpNpc3
import org.rsmod.api.script.onOpNpc4
import org.rsmod.api.spells.autocast.MagicSpellbookManager
import org.rsmod.api.table.PotionRow
import org.rsmod.content.other.consumables.heart.HeartEffectService
import org.rsmod.content.other.consumables.heart.HeartType
import org.rsmod.content.other.consumables.potion.PotionEffectService
import org.rsmod.content.raids.tob.solo.SoloRaids
import org.rsmod.events.EventBus
import org.rsmod.game.entity.Player
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * The lobby's gear rack beyond its Gear option (the supplies window, set by the supply chest): Spellbook, a choice of
 * spellbook as at a house's occult altar, Pre-pot, which readies the whole party at once, and Setups, your saved gear.
 */
class GearRack
@Inject
constructor(
    private val raids: SoloRaids,
    private val spellbooks: MagicSpellbookManager,
    private val potions: PotionEffectService,
    private val hearts: HeartEffectService,
    private val launcher: ProtectedAccessLauncher,
    private val eventBus: EventBus,
    private val parties: TobParties,
) : PluginScript() {
    private val beforeHeart: List<PotionRow> by lazy { BEFORE_HEART.map(::potion) }
    private val afterHeart: List<PotionRow> by lazy { AFTER_HEART.map(::potion) }

    override fun ScriptContext.startup() {
        onOpNpc2(TobLobby.GEAR) { spellbook() }
        onOpNpc3(TobLobby.GEAR) { prePot() }
        onOpNpc4(TobLobby.GEAR) { gearUp() }
        raids.prePot = { it.prePot() }
    }

    /**
     * Setups: with a team setup loaded for your party, Load Set from any of its seats, or gear from scratch in the
     * supplies window; your own saved setups either way.
     */
    private suspend fun ProtectedAccess.gearUp() {
        val team = parties[player.username]?.takeIf { parties.inParty(player.username) }?.teamSetup ?: return setups()
        val seats = team.seats.withIndex().filter { it.value.gear != null }
        val lines = seats.map { (i, s) -> "Load Set: Player ${i + 1}, ${s.role} (${s.gear!!.label()})" }
        val pick = menu("Your team's setups", *(lines + listOf("Gear from scratch", "My own setups", "Done")).toTypedArray())
        when (pick - seats.size) {
            0 -> raids.gearStand?.invoke(this)
            1 -> setups()
            2 -> Unit
            else -> {
                val (i, seat) = seats.getOrNull(pick) ?: return
                val gear = seat.gear ?: return
                gear.applyTo(player, eventBus)
                spellbooks.setSpellbook(player, gear.book)
                mes("You load Player ${i + 1}'s set, the ${seat.role}.")
            }
        }
    }

    /** Your saved setups: load, save over or delete any of the [PersonalSetups.SLOTS]. */
    private suspend fun ProtectedAccess.setups() {
        while (true) {
            val slots = (0 until PersonalSetups.SLOTS).map { PersonalSetups.get(player, it) }
            val lines = slots.mapIndexed { i, setup -> "Setup ${i + 1}: ${setup?.let { "${it.label()} (${it.book.label})" } ?: "empty"}" }
            val pick = menu("Your setups", *(lines + "Done").toTypedArray())
            val setup = slots.getOrNull(pick) ?: if (pick >= slots.size) return else null
            val n = pick + 1
            if (setup == null) {
                PersonalSetups.save(player, pick, GearSetup.capture(player, spellbooks.activeSpellbook(player)))
                mes("Saved what you're wearing and carrying, and your spellbook, as setup $n.")
                continue
            }
            when (menu("Setup $n: ${setup.label()}", "Load it", "Save what I have over it", "Delete it", "Back")) {
                0 -> {
                    setup.applyTo(player, eventBus)
                    spellbooks.setSpellbook(player, setup.book)
                    mes("You load setup $n.")
                    return
                }
                1 -> {
                    PersonalSetups.save(player, pick, GearSetup.capture(player, spellbooks.activeSpellbook(player)))
                    mes("Setup $n now holds what you're wearing and carrying, and your spellbook.")
                }
                2 -> {
                    PersonalSetups.delete(player, pick)
                    mes("Setup $n deleted.")
                }
            }
        }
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
        if (party.first() !== player) return mes("Only ${party.first().displayName}, your party's leader, can pre-pot the party.")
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
        // the divines' damage lands after the tick's interactions, so the top-up queues in behind it
        player.afterInteraction += { setHitpoints(player) }
        player.statRestore(PRAYER)
        player.mes("You're pre-potted: 121 Hitpoints, full prayer, and a menaphite remedy, divine ranging, divine super combat, saturated heart, stamina and extended anti-venom+.")
    }

    private fun potion(obj: String): PotionRow {
        val id = obj.asRSCM(RSCMType.OBJ)
        return PotionRow.all().first { row -> row.items.any { it.id == id } }
    }

    /** Through statAdd/statSub, not the stat map: those send the client the new level. */
    private fun setHitpoints(player: Player) {
        val delta = PRE_POT_HITPOINTS - player.stat(HITPOINTS)
        if (delta > 0) player.statAdd(HITPOINTS, delta, 0) else if (delta < 0) player.statSub(HITPOINTS, -delta, 0)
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
        const val PRAYER = "stat.prayer"
        const val PRE_POT_HITPOINTS = 121
        val BEFORE_HEART = listOf("obj.4dosestatrenewal", "obj.4dosedivinerange", "obj.4dosedivinecombat")
        val AFTER_HEART = listOf("obj.4dosestamina", "obj.extended_antivenom+4")
    }
}
