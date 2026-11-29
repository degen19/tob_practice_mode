package org.rsmod.content.raids.tob.lobby

import dev.openrune.rscm.RSCM
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.util.Wearpos
import jakarta.inject.Inject
import kotlin.math.min
import org.rsmod.api.combat.commons.CombatAttack
import org.rsmod.api.combat.commons.styles.AttackStyle
import org.rsmod.api.combat.commons.styles.RangedAttackStyle
import org.rsmod.api.combat.commons.styles.StyleAttackRanges
import org.rsmod.api.config.refs.params
import org.rsmod.api.player.PracticeSettings
import org.rsmod.api.game.process.GameLifecycle
import org.rsmod.api.player.events.PlayerHitEvents
import org.rsmod.api.player.events.interact.HeldEquipEvents
import org.rsmod.api.player.righthand
import org.rsmod.api.player.ui.ifSetText
import org.rsmod.api.script.onPlayerLogin
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.game.MapClock
import org.rsmod.game.entity.PlayerList
import org.rsmod.api.player.hit.modifier.NoopPlayerHitModifier
import org.rsmod.api.player.hit.queueHit
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stat.baseHitpointsLvl
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.player.stat.statHeal
import org.rsmod.api.player.vars.intVarp
import org.rsmod.api.script.onEvent
import org.rsmod.api.script.onOpHeld1
import org.rsmod.api.table.PotionRow
import org.rsmod.api.weapons.RangedWeapon
import org.rsmod.api.weapons.WeaponAttackManager
import org.rsmod.api.weapons.WeaponMap
import org.rsmod.api.weapons.WeaponRepository
import org.rsmod.content.other.consumables.potion.PotionEffectService
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.PathingEntity
import org.rsmod.api.player.ui.PlayerInterfaceUpdates
import org.rsmod.game.entity.Player
import org.rsmod.game.hit.HitType
import org.rsmod.game.inv.InvObj
import org.rsmod.game.inv.Inventory
import org.rsmod.game.inv.isType
import org.rsmod.plugin.module.PluginModule
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/** The supply chest's Fun Items: smelling salts, the super surge potion and the undying phoenix necklace. */
class FunItems @Inject constructor(private val potions: PotionEffectService, private val clock: MapClock, private val players: PlayerList) : PluginScript() {
    private var Player.specialEnergy by intVarp("varp.sa_energy")

    private val labelsDue = java.util.WeakHashMap<Player, Int>()

    private val firstById: Map<Int, String> by lazy { FIRST_IDS.mapKeys { it.key.asRSCM(RSCMType.OBJ) } }
    private val relabelled = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Player, Boolean>())
    private val sackCarriers = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Player, Boolean>())

    private val salts: PotionRow by lazy {
        val id = REAL_SALTS.asRSCM(RSCMType.OBJ)
        PotionRow.all().first { row -> row.items.any { it.id == id } }
    }

    override fun ScriptContext.startup() {
        onOpHeld1(SALTS) { crushSalts(it.inventory, it.slot) }
        onOpHeld1(SUPER_SURGE) { drinkSuperSurge() }
        onEvent<PlayerHitEvents.Impact> { undyingPhoenix(player) }
        onEvent<HeldEquipEvents.WearposChange> { if (wearpos == Wearpos.RightHand) labelsDue[player] = clock.cycle + 1 }
        onPlayerLogin {
            renumberSaved(player)
            labelsDue[player] = clock.cycle + 2
        }
        onEvent<GameLifecycle.StartCycle> {
            relabel()
            runeSack()
        }
    }

    /**
     * Santa's rune sack: carrying it is standing at the Fountain of Rune (every rune unlimited, none used), so the
     * fountain's varbit is on while it's in your inventory. Only the sack's own setting is cleared when it goes.
     */
    private fun runeSack() {
        for (player in players) {
            val carrying = player.inv.any { it.isType(RUNE_SACK) }
            if (carrying == (player in sackCarriers)) continue
            VarPlayerIntMapSetter.set(player, FOUNTAIN_OF_RUNE, if (carrying) 1 else 0)
            if (carrying) sackCarriers += player else sackCarriers -= player
        }
    }

    /**
     * The Fun Items first shipped under ids past the highest a worn obj can be sent to the client (63487), now the
     * `_v1` objs: a save holding one gets the current item at login.
     */
    private fun renumberSaved(player: Player) {
        var changed = false
        for (inv in player.invMap.values) {
            for (slot in inv.indices) {
                val obj = inv[slot] ?: continue
                val now = firstById[obj.id] ?: continue
                inv[slot] = InvObj(now, obj.count, obj.vars)
                changed = true
            }
        }
        if (!changed) return
        player.rebuildAppearance()
        PlayerInterfaceUpdates.updateCombatTab(player)
    }

    /**
     * The combat tab names its styles from the weapon's category (the crossbow's, for the Charged ballista), so the
     * ballista's are written over them a tick after it's wielded (after the client's own redraw), and the crossbow's
     * put back when another crossbow takes its place (the category, so the client's redraw, doesn't change then).
     */
    private fun relabel() {
        if (labelsDue.isEmpty()) return
        val due = labelsDue.filterValues { it <= clock.cycle }.keys
        for (player in due) {
            labelsDue.remove(player)
            if (player.accountId < 0) continue
            val wielding = player.righthand.isType(ChargedBallistaWeapons.BALLISTA)
            when {
                wielding -> {
                    BallistaMode.entries.forEachIndexed { i, mode -> player.ifSetText(STYLE_TEXTS[i], mode.label) }
                    relabelled += player
                }
                player in relabelled -> {
                    CROSSBOW_LABELS.forEachIndexed { i, label -> player.ifSetText(STYLE_TEXTS[i], label) }
                    relabelled -= player
                }
            }
        }
    }

    /** The ToA smelling salts' own effect (combat stats 11 + 16% over base, held for 8 minutes), anywhere. */
    private fun ProtectedAccess.crushSalts(inventory: Inventory, slot: Int) {
        if (!PracticeSettings.infiniteSuppliesFor(player)) inventory[slot] = null
        anim(USE_ANIM)
        potions.apply(this, salts.effect)
        mes("You crush the smelling salts.")
    }

    /** A surge potion's 25% special attack energy, with no cooldown and no doses to run out of. */
    private fun ProtectedAccess.drinkSuperSurge() {
        if (player.specialEnergy >= MAX_SPECIAL) return mes("Drinking this would have no effect.")
        anim(USE_ANIM)
        soundSynth(DRINK_SOUND)
        player.specialEnergy = (player.specialEnergy + SURGE_RESTORE).coerceAtMost(MAX_SPECIAL)
        mes("You drink some of your super surge potion.")
    }

    /** As a phoenix necklace (below 20% Hitpoints, heal 30% and clear the queued hits), but it stays on. */
    private fun undyingPhoenix(player: Player) {
        val hp = player.hitpoints
        val max = player.baseHitpointsLvl
        if (hp <= 0 || hp * 5 >= max) return
        if (!player.worn[Wearpos.Front.slot].isType(UNDYING_PHOENIX)) return
        player.statHeal("stat.hitpoints", constant = max * 3 / 10, percent = 0)
        player.clearQueue("queue.hit")
        player.mes("Your undying phoenix necklace heals you.")
    }

    private companion object {
        const val SALTS = "obj.tob_fun_smelling_salts"
        val FIRST_IDS =
            mapOf(
                "obj.tob_fun_smelling_salts_v1" to SALTS,
                "obj.tob_fun_super_surge_v1" to "obj.tob_fun_super_surge",
                "obj.tob_fun_undying_phoenix_v1" to "obj.tob_fun_undying_phoenix",
                "obj.tob_fun_charged_ballista_v1" to "obj.tob_fun_charged_ballista",
            )
        const val REAL_SALTS = "obj.toa_supply_stats_2"
        const val SUPER_SURGE = "obj.tob_fun_super_surge"
        const val UNDYING_PHOENIX = "obj.tob_fun_undying_phoenix"
        const val RUNE_SACK = "obj.tob_fun_santas_rune_sack"
        const val FOUNTAIN_OF_RUNE = "varbit.fountain_of_rune_active"
        const val USE_ANIM = "seq.human_eat"
        const val DRINK_SOUND = "synth.liquid"
        const val SURGE_RESTORE = 250
        const val MAX_SPECIAL = 1000
        val STYLE_TEXTS = listOf("component.combat_interface:0_text", "component.combat_interface:1_text", "component.combat_interface:2_text")
        val CROSSBOW_LABELS = listOf("Accurate", "Rapid", "Longrange")
    }
}

class FunItemsModule : PluginModule() {
    override fun bind() {
        addSetBinding<WeaponMap>(ChargedBallistaWeapons::class.java)
    }
}

class ChargedBallistaWeapons : WeaponMap {
    override fun WeaponRepository.register(manager: WeaponAttackManager) {
        register(BALLISTA, ChargedBallista(manager))
        StyleAttackRanges.register(BALLISTA.asRSCM(RSCMType.OBJ)) { BallistaMode.of(it).range }
    }

    /**
     * The Charged ballista: fires with no ammo, and every shot is a ruby bolt's Blood forfeit with the Zaryte
     * crossbow's numbers (22% of the target's current Hitpoints, at most 110), costing the shooter 10% of theirs.
     * Its style sets its speed, range and shots ([BallistaMode]).
     */
    private class ChargedBallista(private val manager: WeaponAttackManager) : RangedWeapon {
        override suspend fun ProtectedAccess.attack(target: Npc, attack: CombatAttack.Ranged): Boolean {
            shoot(target, attack, target.hitpoints)
            return true
        }

        override suspend fun ProtectedAccess.attack(target: Player, attack: CombatAttack.Ranged): Boolean {
            shoot(target, attack, target.hitpoints)
            return true
        }

        private fun ProtectedAccess.shoot(target: PathingEntity, attack: CombatAttack.Ranged, targetHp: Int) {
            val mode = BallistaMode.of(attack.style)
            manager.playWeaponFx(this, attack)
            val projType = RSCM.getReverseMapping(RSCMType.PROJANIM, zaryteProj)
            val travel = RSCM.getReverseMapping(RSCMType.SPOTANIM, rubyBolt.param(params.proj_travel).id)
            repeat(mode.shots) {
                val (serverDelay, clientDelay) = manager.spawnProjectile(this, target, travel, projType).durations
                val damage = min(BLOOD_FORFEIT_CAP, targetHp * BLOOD_FORFEIT_PERCENT / 100)
                val selfDamage = player.hitpoints / 10
                if (selfDamage > 0) player.queueHit(1, HitType.Typeless, selfDamage, NoopPlayerHitModifier)
                target.spotanim(RUBY_SPOTANIM, delay = clientDelay)
                manager.soundArea(target, RUBY_SYNTH, delay = clientDelay)
                manager.giveCombatXp(this, target, attack, damage)
                manager.queueRangedHit(this, target, null, damage, clientDelay, serverDelay)
            }
            manager.setNextAttackDelay(this, mode.ticks)
            manager.continueCombat(this, target)
        }

        private val rubyBolt by lazy { dev.openrune.ServerCacheManager.getItem(RUBY_BOLTS.asRSCM(RSCMType.OBJ))!! }

        private val zaryteProj by lazy {
            dev.openrune.ServerCacheManager.getItem(BALLISTA.asRSCM(RSCMType.OBJ))!!.param(params.proj_type).id
        }
    }

    companion object {
        const val BALLISTA = "obj.tob_fun_charged_ballista"
        const val RUBY_BOLTS = "obj.dragon_bolts_enchanted_ruby"
        const val RUBY_SPOTANIM = "spotanim.xbows_blood_sacrifice_spot_anim"
        const val RUBY_SYNTH = "synth.blood_sacrifice"
        const val BLOOD_FORFEIT_PERCENT = 22
        const val BLOOD_FORFEIT_CAP = 110
    }
}

/** The Charged ballista's styles: Accurate is Machine gun, Longrange is Turret (two shots an attack). */
enum class BallistaMode(val label: String, val ticks: Int, val range: Int, val shots: Int) {
    MachineGun("Machine gun", ticks = 3, range = 8, shots = 1),
    Rapid("Rapid", ticks = 4, range = 10, shots = 1),
    Turret("Turret", ticks = 2, range = 6, shots = 2);

    companion object {
        fun of(style: RangedAttackStyle?): BallistaMode =
            when (style) {
                RangedAttackStyle.Accurate -> MachineGun
                RangedAttackStyle.Longrange -> Turret
                else -> Rapid
            }

        fun of(style: AttackStyle?): BallistaMode =
            when (style) {
                AttackStyle.AccurateRanged -> MachineGun
                AttackStyle.LongrangeRanged -> Turret
                else -> Rapid
            }
    }
}
