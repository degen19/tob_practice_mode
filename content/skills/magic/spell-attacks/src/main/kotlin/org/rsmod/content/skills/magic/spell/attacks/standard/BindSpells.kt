package org.rsmod.content.skills.magic.spell.attacks.standard

import jakarta.inject.Inject
import org.rsmod.api.combat.commons.CombatAttack
import org.rsmod.api.combat.commons.CombatEffects
import org.rsmod.api.combat.manager.MagicRuneManager.Companion.isFailure
import org.rsmod.api.config.refs.params
import org.rsmod.api.player.hat
import org.rsmod.api.player.isValidTarget
import org.rsmod.api.player.legs
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.torso
import org.rsmod.api.random.GameRandom
import org.rsmod.api.spells.attack.SpellAttack
import org.rsmod.api.spells.attack.SpellAttackManager
import org.rsmod.api.spells.attack.SpellAttackMap
import org.rsmod.api.spells.attack.SpellAttackRepository
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.PathingEntity
import org.rsmod.game.entity.Player
import org.rsmod.game.inv.isType
import org.rsmod.game.queue.WorldQueueList
import org.rsmod.game.type.getOrNull

/**
 * Bind, Snare and Entangle (wiki): they hold the target for 8, 16 and 24 ticks, Snare and Entangle hitting up to 2
 * and 5 on the way. A splash holds nothing. Swampbark helm, body and legs add 2 ticks each. Protect from Magic
 * no longer halves the hold (2019). A target already held, or in its immunity after a hold, can't be bound.
 */
class BindSpells
@Inject
constructor(private val random: GameRandom, private val worldQueues: WorldQueueList) :
    SpellAttackMap {
    override fun SpellAttackRepository.register(manager: SpellAttackManager) {
        for (spell in BindSpell.entries) register(spell.obj, BindSpellAttack(manager, spell))
    }

    internal enum class BindSpell(
        val obj: String,
        val maxHit: Int,
        val holdTicks: Int,
        val impact: String,
        val castSound: String,
        val hitSound: String,
    ) {
        Bind("obj.20_bind", 0, 8, "spotanim.bind_impact", "synth.bind_cast", "synth.bind_impact"),
        Snare("obj.50_snare", 2, 16, "spotanim.snare_impact", "synth.snare_cast_and_fire", "synth.snare_impact"),
        Entangle("obj.79_entangle", 5, 24, "spotanim.entangle_impact", "synth.entangle_cast_and_fire", "synth.entangle_hit"),
    }

    private inner class BindSpellAttack(
        private val manager: SpellAttackManager,
        private val spell: BindSpell,
    ) : SpellAttack {
        override suspend fun ProtectedAccess.attack(target: Npc, attack: CombatAttack.Spell) {
            cast(target, attack)
        }

        override suspend fun ProtectedAccess.attack(target: Player, attack: CombatAttack.Spell) {
            cast(target, attack)
        }

        private fun ProtectedAccess.cast(target: PathingEntity, attack: CombatAttack.Spell) {
            when {
                held(target) -> return refuse("Your target is already held by a magical force.")
                immune(target) -> return refuse("The target is currently immune to that spell.")
            }
            val castResult = manager.attemptCast(this, attack)
            if (castResult.isFailure()) return

            val staff = getOrNull(attack.weapon)?.isCategoryType("category.staff") == true
            player.anim(if (staff) CAST_ANIM_STAFF else CAST_ANIM, priority = 6)
            spotanim(CAST_SPOTANIM, height = 92)

            val proj = manager.spawnProjectile(this, target, TRAVEL_SPOTANIM, "projanim.magic_spell")
            val (serverDelay, clientDelay) = proj.durations
            val spellObj = attack.spell.obj

            if (manager.rollSplash(this, target, attack, castResult)) {
                manager.playSplashFx(this, target, clientDelay, spell.castSound, soundRadius = 8)
                manager.queueSplashHit(this, target, spellObj, clientDelay, serverDelay)
                manager.continueCombatIfAutocast(this, target)
                return
            }

            val damage = if (spell.maxHit > 0) manager.rollMaxHit(this, target, attack, castResult, spell.maxHit) else 0
            manager.playHitFx(
                source = this,
                target = target,
                clientDelay = clientDelay,
                castSound = spell.castSound,
                soundRadius = 8,
                hitSpot = spell.impact,
                hitSpotHeight = 0,
                hitSound = spell.hitSound,
            )
            manager.giveCombatXp(this, target, attack, damage)
            manager.queueMagicHit(this, target, spellObj, damage, clientDelay, serverDelay)
            queueHold(target, spell.holdTicks + swampbarkTicks(player), serverDelay)
            manager.continueCombatIfAutocast(this, target)
        }

        private fun ProtectedAccess.refuse(message: String) {
            mes(message)
            manager.stopCombat(this)
        }

        private fun ProtectedAccess.queueHold(target: PathingEntity, ticks: Int, serverDelay: Int) {
            val caster = player
            val stillValid: () -> Boolean =
                when (target) {
                    is Npc -> {
                        val castUid = target.uid
                        { target.uid == castUid && target.hitpoints > 0 }
                    }
                    is Player -> target::isValidTarget
                }
            worldQueues.add(serverDelay) {
                if (!stillValid() || !caster.isSlotAssigned) return@add
                when (target) {
                    is Npc -> {
                        val resistance = target.visType.paramOrNull(params.freeze_resistance) ?: 0
                        if (resistance == 0 || random.of(100) >= resistance) CombatEffects.freeze(target, ticks)
                    }
                    is Player -> CombatEffects.freeze(target, ticks)
                }
            }
        }
    }

    private fun held(target: PathingEntity): Boolean =
        when (target) {
            is Npc -> CombatEffects.isFrozen(target)
            is Player -> target.isFrozen
        }

    private fun immune(target: PathingEntity): Boolean =
        when (target) {
            is Npc -> target.vars["varn.freeze_immunity_end_clock"] > target.currentMapClock
            is Player -> target.freezeImmune
        }

    internal companion object {
        const val SWAMPBARK_TICKS_PER_PIECE = 2
        private const val CAST_ANIM = "seq.human_castentangle"
        private const val CAST_ANIM_STAFF = "seq.human_castentangle_staff"
        private const val CAST_SPOTANIM = "spotanim.entangle_casting"
        private const val TRAVEL_SPOTANIM = "spotanim.entangle_travel"

        /** Swampbark helm, body and legs: 2 ticks each on a bind spell's hold (the gauntlets and boots add none). */
        fun swampbarkTicks(player: Player): Int =
            listOf(
                player.hat.isType("obj.swampbark_helm"),
                player.torso.isType("obj.swampbark_body"),
                player.legs.isType("obj.swampbark_legs"),
            ).count { it } * SWAMPBARK_TICKS_PER_PIECE
    }
}
