package org.rsmod.content.other.consumables

import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.types.ItemServerType
import dev.openrune.util.Wearpos
import dev.openrune.types.aconverted.interf.IfButtonOp
import jakarta.inject.Inject
import org.rsmod.api.mechanics.toxins.impl.PlayerDisease
import org.rsmod.api.mechanics.toxins.impl.PlayerPoison
import org.rsmod.api.mechanics.toxins.impl.PlayerVenom
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stat.stat
import org.rsmod.api.player.stat.statSub
import org.rsmod.api.script.onIfOverlayButton
import org.rsmod.api.table.FoodRow
import org.rsmod.api.table.PotionEffectRow
import org.rsmod.api.table.PotionRow
import org.rsmod.content.other.consumables.food.ConsumeFoodScript
import org.rsmod.content.other.consumables.potion.ConsumePotionScript
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

class HealthOrbCureScript
@Inject
constructor(
    private val potions: ConsumePotionScript,
    private val foods: ConsumeFoodScript,
    private val fallbacks: HealthOrbFallbacks,
) : PluginScript() {
    private val poisonCurePotions: Map<Int, Pair<PotionRow, ItemServerType>> by lazy { potionsWhere { curesPoisonOrVenom(it) } }

    private val diseaseCurePotions: Map<Int, Pair<PotionRow, ItemServerType>> by lazy { potionsWhere { curesDisease(it) } }

    private val poisonCureFoods: Map<Int, Pair<FoodRow, ItemServerType>> by lazy {
        buildMap {
            for (food in FoodRow.all()) {
                if (food.effect != ARAXYTE_VENOM_SAC) continue
                for (item in food.items) putIfAbsent(item.id, food to item)
            }
        }
    }

    private fun potionsWhere(cures: (PotionEffectRow) -> Boolean): Map<Int, Pair<PotionRow, ItemServerType>> =
        buildMap {
            for (potion in PotionRow.all()) {
                if (!cures(potion.effect)) continue
                for (item in potion.items) putIfAbsent(item.id, potion to item)
            }
        }

    override fun ScriptContext.startup() {
        for (button in HEALTH_ORB_BUTTONS) {
            onIfOverlayButton(button) {
                if (it.op == IfButtonOp.Op1) {
                    cureFromHealthOrb()
                }
            }
        }
    }

    /**
     * The game's orb: the strongest remedy carried, potions first (the longest poison immunity; of one potion, the
     * fewest doses left, then the first in the inventory), then a venom sac, then the prayer book, then Cure Me.
     */
    internal fun ProtectedAccess.cureFromHealthOrb(): Boolean {
        val poisonedOrVenomed = PlayerVenom.isEnvenomed(player) || PlayerPoison.isPoisoned(player)
        val diseased = PlayerDisease.isDiseased(player)
        if (!poisonedOrVenomed && !diseased) return false

        if (poisonedOrVenomed) {
            pick(poisonCurePotions, ::strength)?.let { (slot, potion, item) ->
                return with(potions) { drink(potion, slot, item, player.inv) }
            }
            for (slot in player.inv.indices) {
                val obj = player.inv[slot] ?: continue
                poisonCureFoods[obj.id]?.let { (food, item) ->
                    return with(foods) { consume(food, slot, item, player.inv) }
                }
            }
            return recitePrayer() || with(fallbacks) { cureFromFallbacks() }
        }

        pick(diseaseCurePotions) { 0 }?.let { (slot, potion, item) ->
            return with(potions) { drink(potion, slot, item, player.inv) }
        }
        return false
    }

    private fun ProtectedAccess.pick(cures: Map<Int, Pair<PotionRow, ItemServerType>>, strength: (PotionEffectRow) -> Int): Triple<Int, PotionRow, ItemServerType>? =
        player.inv.indices
            .mapNotNull { slot -> player.inv[slot]?.let { cures[it.id] }?.let { (potion, item) -> Triple(slot, potion, item) } }
            .minWithOrNull(
                compareByDescending<Triple<Int, PotionRow, ItemServerType>> { strength(it.second.effect) }
                    .thenBy { c -> c.second.items.size - c.second.items.indexOfFirst { it.id == c.third.id } }
                    .thenBy { it.first },
            )

    /**
     * The prayer book, read with a holy or hallowed symbol worn: a poison costs (damage - 1) / 2 prayer points, two
     * damage a point when the points run short; venom becomes poison for up to 50 points. Nothing at 0 points.
     */
    private fun ProtectedAccess.recitePrayer(): Boolean {
        if (player.inv.none { it?.id == PRAYER_BOOK.asRSCM(RSCMType.OBJ) }) return false
        val neck = player.worn[Wearpos.Front.slot]?.id
        if (SYMBOLS.none { it.asRSCM(RSCMType.OBJ) == neck }) return false
        val points = player.stat(PRAYER)
        if (points <= 0) return false
        if (PlayerVenom.isEnvenomed(player)) {
            player.statSub(PRAYER, constant = minOf(points, VENOM_COST), percent = 0)
            PlayerVenom.reduceToPoison(player)
            return true
        }
        val damage = PlayerPoison.damageForSeverity(player.vars[POISON_SEVERITY])
        val cost = (damage - 1) / 2
        if (points >= cost) {
            if (cost > 0) player.statSub(PRAYER, constant = cost, percent = 0)
            PlayerPoison.clear(player)
            return true
        }
        player.statSub(PRAYER, constant = points, percent = 0)
        val left = PlayerPoison.severityForInitialDamage(damage - 2 * points)
        PlayerPoison.reduceSeverity(player, player.vars[POISON_SEVERITY] - left)
        return true
    }

    internal companion object {
        val HEALTH_ORB_BUTTONS: List<String> =
            listOf(
                "component.orbs:healthbutton",
                "component.orbs_nomap:healthbutton",
                "component.orbs_osm:healthbutton",
                "component.orbs_osm_nomap:healthbutton",
            )

        private const val KIND_POISON_CURE = "poison_cure"
        private const val KIND_VENOM_CURE = "venom_cure"
        private const val KIND_COMPOUND = "compound"
        private const val KIND_HANDLER = "handler"
        private const val HANDLER_GUTHIX_REST = "guthix_rest"
        private const val HANDLER_RELICYMS_BALM = "relicyms_balm"
        private const val ARAXYTE_VENOM_SAC = "araxyte_venom_sac"

        private const val PRAYER = "stat.prayer"
        private const val POISON_SEVERITY = "varp.poison_severity"
        private const val PRAYER_BOOK = "obj.brain_inv_saradomin_book"
        private val SYMBOLS = listOf("obj.blessedstar", "obj.hallowed_symbol")
        private const val VENOM_COST = 50

        internal fun curesPoisonOrVenom(effect: PotionEffectRow): Boolean =
            when (effect.kind) {
                KIND_POISON_CURE,
                KIND_VENOM_CURE,
                -> true

                KIND_HANDLER -> effect.handler == HANDLER_GUTHIX_REST

                KIND_COMPOUND -> effect.effects.any(::curesPoisonOrVenom)

                else -> false
            }

        /** A cure's strength, as the wiki ranks them: its poison immunity (Guthix rest, which only weakens it, last). */
        internal fun strength(effect: PotionEffectRow): Int =
            when (effect.kind) {
                KIND_POISON_CURE,
                KIND_VENOM_CURE,
                -> effect.poisonImmunity

                KIND_COMPOUND -> effect.effects.maxOfOrNull(::strength) ?: -1

                else -> -1
            }

        internal fun curesDisease(effect: PotionEffectRow): Boolean =
            effect.curesDisease ||
                (effect.kind == KIND_HANDLER && effect.handler == HANDLER_RELICYMS_BALM) ||
                (effect.kind == KIND_COMPOUND && effect.effects.any(::curesDisease))
    }
}
