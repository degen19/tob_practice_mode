package org.rsmod.content.other.consumables

import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.types.ItemServerType
import dev.openrune.types.aconverted.interf.IfButtonOp
import jakarta.inject.Inject
import org.rsmod.api.combat.commons.magic.Spellbook
import org.rsmod.api.combat.manager.MagicRuneManager
import org.rsmod.api.combat.manager.MagicRuneManager.Companion.isFailure
import org.rsmod.api.mechanics.toxins.impl.PlayerDisease
import org.rsmod.api.mechanics.toxins.impl.PlayerPoison
import org.rsmod.api.mechanics.toxins.impl.PlayerVenom
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stat.baseDefenceLvl
import org.rsmod.api.player.stat.magicLvl
import org.rsmod.api.player.stat.statAdvance
import org.rsmod.api.script.onIfOverlayButton
import org.rsmod.api.spells.MagicSpellRegistry
import org.rsmod.api.spells.runes.MagicRunes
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
    private val spells: MagicSpellRegistry,
    private val runes: MagicRuneManager,
) : PluginScript() {
    private val poisonCurePotions: Map<Int, Pair<PotionRow, ItemServerType>> by lazy {
        buildMap {
            for (potion in PotionRow.all()) {
                if (!curesPoisonOrVenom(potion.effect)) continue
                for (item in potion.items) {
                    putIfAbsent(item.id, potion to item)
                }
            }
        }
    }

    private val diseaseCurePotions: Map<Int, Pair<PotionRow, ItemServerType>> by lazy {
        buildMap {
            for (potion in PotionRow.all()) {
                if (!curesDisease(potion.effect)) continue
                for (item in potion.items) {
                    putIfAbsent(item.id, potion to item)
                }
            }
        }
    }

    private val poisonCureFoods: Map<Int, Pair<FoodRow, ItemServerType>> by lazy {
        buildMap {
            for (food in FoodRow.all()) {
                if (food.effect != ARAXYTE_VENOM_SAC) continue
                for (item in food.items) {
                    putIfAbsent(item.id, food to item)
                }
            }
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

    internal fun ProtectedAccess.cureFromHealthOrb(): Boolean {
        val poisonedOrVenomed =
            PlayerVenom.isEnvenomed(player) || PlayerPoison.isPoisoned(player)
        val diseased = PlayerDisease.isDiseased(player)
        if (!poisonedOrVenomed && !diseased) {
            return false
        }

        if (poisonedOrVenomed) {
            for (slot in player.inv.indices) {
                val obj = player.inv[slot] ?: continue
                poisonCurePotions[obj.id]?.let { (potion, item) ->
                    return with(potions) { drink(potion, slot, item, player.inv) }
                }
                poisonCureFoods[obj.id]?.let { (food, item) ->
                    return with(foods) { consume(food, slot, item, player.inv) }
                }
            }
            return tryCastCureMe()
        }

        for (slot in player.inv.indices) {
            val obj = player.inv[slot] ?: continue
            diseaseCurePotions[obj.id]?.let { (potion, item) ->
                return with(potions) { drink(potion, slot, item, player.inv) }
            }
        }
        return false
    }

    private fun ProtectedAccess.tryCastCureMe(): Boolean {
        if (player.vars[SPELLBOOK_VARBIT] != Spellbook.Lunars.varValue) {
            return false
        }
        if (player.baseDefenceLvl < LUNAR_DEFENCE_REQ) {
            return false
        }
        val spellObj = ServerCacheManager.getItem(CURE_ME_OBJ.asRSCM(RSCMType.OBJ)) ?: return false
        val spell = spells.getObjSpell(spellObj) ?: return false
        if (player.magicLvl < spell.levelReq) {
            return false
        }
        if (runes.validateSpell(player, spell).any(MagicRunes.Validation::isInvalid)) {
            return false
        }
        if (runes.attemptCast(player, spell).isFailure()) {
            return false
        }
        player.statAdvance("stat.magic", spell.castXp)
        anim(CURE_ME_ANIM)
        spotanim(CURE_ME_SPOTANIM, height = CURE_ME_SPOTANIM_HEIGHT)
        soundSynth(CURE_ME_SOUND)
        if (!PlayerVenom.reduceToPoison(player)) {
            PlayerPoison.clear(player)
        }
        mes("You have cured yourself of poison.")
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

        private const val SPELLBOOK_VARBIT = "varbit.spellbook"
        private const val LUNAR_DEFENCE_REQ = 40
        private const val CURE_ME_OBJ = "obj.71_cure_me"
        private const val CURE_ME_ANIM = "seq.quest_lunar_pushing_magic_animation"
        private const val CURE_ME_SPOTANIM = "spotanim.quest_lunar_cure_me_spot"
        private const val CURE_ME_SPOTANIM_HEIGHT = 92
        private const val CURE_ME_SOUND = "synth.tbcu_diseasecure"

        internal fun curesPoisonOrVenom(effect: PotionEffectRow): Boolean =
            when (effect.kind) {
                KIND_POISON_CURE,
                KIND_VENOM_CURE,
                    -> true

                KIND_HANDLER -> effect.handler == HANDLER_GUTHIX_REST

                KIND_COMPOUND -> effect.effects.any(::curesPoisonOrVenom)

                else -> false
            }

        internal fun curesDisease(effect: PotionEffectRow): Boolean =
            effect.curesDisease ||
                (effect.kind == KIND_HANDLER && effect.handler == HANDLER_RELICYMS_BALM) ||
                (effect.kind == KIND_COMPOUND && effect.effects.any(::curesDisease))
    }
}
