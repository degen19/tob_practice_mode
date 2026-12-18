package org.rsmod.content.skills.magic.arceuus

import org.rsmod.game.entity.ThrallRules
import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.types.MoveRestrict
import dev.openrune.types.NpcMode
import jakarta.inject.Inject
import kotlin.math.abs
import kotlin.math.max
import org.rsmod.api.combat.manager.MagicRuneManager
import org.rsmod.api.combat.manager.MagicRuneManager.Companion.isFailure
import org.rsmod.api.game.process.GameLifecycle
import org.rsmod.api.npc.hit.modifier.NpcHitModifier
import org.rsmod.api.npc.hit.queueHit
import org.rsmod.api.player.PracticeSettings
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stat.magicLvl
import org.rsmod.api.player.stat.stat
import org.rsmod.api.player.stat.statSub
import org.rsmod.api.player.vars.boolVarBit
import org.rsmod.api.random.GameRandom
import org.rsmod.api.repo.npc.NpcRepository
import org.rsmod.api.repo.world.WorldRepository
import org.rsmod.api.script.onEvent
import org.rsmod.api.script.onIfOverlayButton
import org.rsmod.api.script.onOpHeld1
import org.rsmod.api.script.onPlayerLogin
import org.rsmod.api.spells.MagicSpellRegistry
import org.rsmod.game.MapClock
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.hit.HitType
import org.rsmod.game.interact.InteractionNpcOp
import org.rsmod.game.interact.InteractionNpcT
import org.rsmod.game.interact.InteractionOp
import org.rsmod.game.inv.isType
import org.rsmod.game.movement.MoveSpeed
import org.rsmod.game.proj.ProjAnim
import org.rsmod.map.CoordGrid
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext
import org.rsmod.routefinder.collision.CollisionFlagMap
import org.rsmod.routefinder.flag.CollisionFlag

private var Player.thrallActive by boolVarBit("varbit.arceuus_resurrection_active")

private var Player.thrallCooldown by boolVarBit("varbit.arceuus_resurrection_cooldown")

private val NoopNpcHitModifier = NpcHitModifier {}

/**
 * Thralls (Arceuus, the nine Resurrect spells; needs the Book of the dead held or worn). A thrall
 * rises beside you, follows you and attacks whatever you're attacking every 4 ticks. It always
 * hits, for 0 up to 1 (lesser), 2 (superior) or 3 (greater): ghosts with magic, skeletons with
 * ranged, zombies in melee. It stays for 0.6 seconds per Magic level (a tick per level), one
 * thrall at a time (casting again replaces it), raising one costs 2, 4 or 6 prayer points, and
 * the spell can't be cast again for 10 seconds. Ghosts and skeletons attack from 6 tiles.
 *
 * The Impish whistle's override (League VI) turns them into imps: the same thralls and hits with the imps' looks,
 * projectiles and sounds (tob-recorder: 1,769 magic, 258 ranged and 352 melee imp attacks, cast with the same spell).
 */
class ThrallScript
@Inject
constructor(
    private val spells: MagicSpellRegistry,
    private val runes: MagicRuneManager,
    private val npcRepo: NpcRepository,
    private val worldRepo: WorldRepository,
    private val collision: CollisionFlagMap,
    private val random: GameRandom,
    private val clock: MapClock,
) : PluginScript() {
    private class Live(val owner: Player, val npc: Npc, val kind: Thrall, val until: Int, val imp: Boolean) {
        var nextAttack = 0
        var target: Npc? = null
    }

    private val live = HashMap<Player, Live>()
    private val cooldownUntil = HashMap<Player, Int>()

    private class LateSound(val at: Int, val npc: Npc, val synth: String)

    private val lateSounds = ArrayList<LateSound>()

    override fun ScriptContext.startup() {
        for (kind in Thrall.entries) {
            onIfOverlayButton("component.magic_spellbook:${kind.component}") { cast(kind) }
        }
        onEvent<GameLifecycle.StartCycle> { tick() }
        onOpHeld1(IMP_WHISTLE) {
            PracticeSettings.toggleImpThralls(player)
            mes(if (PracticeSettings.impThralls(player)) "Your thralls will rise as imps." else "Your thralls will rise as themselves.")
        }
        org.rsmod.api.player.SpellResets.register { player ->
            live[player]?.let { dismiss(it, expired = false) }
            cooldownUntil.remove(player)
            player.thrallCooldown = false
        }
        onPlayerLogin {
            player.thrallActive = false
            player.thrallCooldown = false
        }
    }

    private fun ProtectedAccess.cast(kind: Thrall) {
        if (BOOK !in player.inv && player.worn.objs.none { it.isType(BOOK) }) {
            mes("You need the Book of the Dead to cast this spell.")
            return
        }
        if ((cooldownUntil[player] ?: 0) > clock.cycle) {
            mes("You can't resurrect a thrall again so soon.")
            return
        }
        if (player.stat("stat.prayer") < kind.prayerCost) {
            mes("You don't have enough prayer points to cast this spell.")
            return
        }
        val spellObj = ServerCacheManager.getItem(kind.spellObj.asRSCM(RSCMType.OBJ)) ?: return
        val spell = spells.getObjSpell(spellObj) ?: return
        if (runes.attemptCast(player, spell).isFailure()) {
            return
        }
        statAdvance("stat.magic", spell.castXp)
        player.statSub("stat.prayer", constant = kind.prayerCost, percent = 0)
        live[player]?.let { dismiss(it, expired = false) }
        anim(CAST_ANIM)
        spotanim(kind.castSpotanim)
        soundSynth(kind.castSound)
        summon(player, kind)
    }

    private fun summon(owner: Player, kind: Thrall) {
        val tile = spawnTile(owner)
        val imp = PracticeSettings.impThralls(owner)
        val npc = Npc(if (imp) kind.impNpc else kind.npc, tile)
        npcRepo.add(npc, Int.MAX_VALUE)
        npc.respawns = false
        npc.mode = NpcMode.None
        npc.ignoreCombatInteractions = true
        npc.moveRestrict = MoveRestrict.PassThru
        npc.defaultMoveSpeed = MoveSpeed.Walk
        (if (imp) kind.style.impSpawnAnim else kind.spawnAnim)?.let { npc.anim(it) }
        val now = clock.cycle
        if (imp) {
            npc.spotanim(kind.style.impSpawnSpot)
            for (synth in kind.style.impSpawnSounds) lateSounds += LateSound(now + 1, npc, synth)
        }
        val thrall = Live(owner, npc, kind, now + max(1, owner.magicLvl), imp)
        thrall.nextAttack = now + FIRST_ATTACK
        live[owner] = thrall
        cooldownUntil[owner] = now + COOLDOWN_TICKS
        owner.thrallActive = true
        owner.thrallCooldown = true
    }

    private fun spawnTile(owner: Player): CoordGrid {
        val c = owner.coords
        for ((dx, dz) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1, -1 to -1, 1 to 1, -1 to 1, 1 to -1)) {
            val t = c.translate(dx, dz)
            if (collision[t.x, t.z, t.level] and (CollisionFlag.BLOCK_WALK or CollisionFlag.LOC) == 0) return t
        }
        return c
    }

    private fun tick() {
        val now = clock.cycle
        lateSounds.removeAll { late ->
            if (late.at > now) return@removeAll false
            if (late.npc.isSlotAssigned) worldRepo.soundArea(late.npc, late.synth, radius = IMP_SOUND_RADIUS)
            true
        }
        for ((player, until) in cooldownUntil.entries.toList()) {
            if (until <= now) {
                cooldownUntil.remove(player)
                player.thrallCooldown = false
            }
        }
        for (thrall in live.values.toList()) {
            val owner = thrall.owner
            val npc = thrall.npc
            val gone = !owner.isSlotAssigned || !npc.isSlotAssigned
            if (gone || now >= thrall.until) {
                dismiss(thrall, expired = !gone)
                continue
            }
            follow(thrall)
            attack(thrall, now)
        }
    }

    private fun follow(thrall: Live) {
        val npc = thrall.npc
        val owner = thrall.owner
        val dist = max(abs(npc.coords.x - owner.coords.x), abs(npc.coords.z - owner.coords.z))
        if (npc.coords.level != owner.coords.level || dist > TELEPORT_DISTANCE) {
            npc.telejump(collision, spawnTile(owner))
            return
        }
        val target = thrall.target
        if (target != null && valid(target, owner) && !ThrallRules.blocked(npc.coords, target)) {
            return
        }
        if (dist > 1) npc.walk(owner.coords)
    }

    private fun attack(thrall: Live, now: Int) {
        val owner = thrall.owner
        val fighting = fightingTarget(owner)
        if (fighting != null && valid(fighting, owner)) thrall.target = fighting
        val target = thrall.target?.takeIf { valid(it, owner) }
        if (target == null) {
            thrall.target = null
            return
        }
        val npc = thrall.npc
        if (ThrallRules.blocked(npc.coords, target)) return
        if (now < thrall.nextAttack) return
        val dist = edgeDistance(npc, target)
        val reach = if (thrall.kind.style == Style.Melee) 1 else RANGED_REACH
        if (dist == 0) {
            npc.walk(owner.coords)
            return
        }
        if (dist > reach) {
            npc.walk(target.coords)
            return
        }
        thrall.nextAttack = now + ATTACK_SPEED
        npc.faceNpc(target)
        val style = thrall.kind.style
        npc.anim(if (thrall.imp) style.impAttackAnim else thrall.kind.attackAnim)
        if (thrall.imp) {
            // an imp's sounds come the tick after its attack animation, its bolt's flight a tick after those
            // (tob-recorder: 1,551 of 1,551 jumps, 1,540 of 1,554 throws, 1,303 of 1,551 flights; melee 188 of 188)
            for (synth in style.impSounds) lateSounds += LateSound(now + 1, npc, synth)
            if (style == Style.Magic) lateSounds += LateSound(now + 2, npc, IMP_MAGIC_FLY_SOUND)
        } else {
            when (style) {
                Style.Magic -> worldRepo.soundArea(npc, GHOST_ATTACK_SOUND, radius = GHOST_ATTACK_RADIUS)
                Style.Melee -> worldRepo.soundArea(npc, ZOMBIE_ATTACK_SOUND, radius = ZOMBIE_ATTACK_RADIUS)
                Style.Ranged -> {}
            }
        }
        val damage = random.of(0, thrall.kind.maxHit)
        val delay =
            when (style) {
                Style.Melee -> 1
                Style.Ranged ->
                    if (thrall.imp) projectile(npc, target, IMP_RANGED_TRAVEL, RANGED_DELAY, IMP_RANGED_HEIGHT)
                    else projectile(npc, target, "spotanim.thrall_ranged_travel", RANGED_DELAY, RANGED_HEIGHT)
                Style.Magic -> projectile(npc, target, if (thrall.imp) IMP_MAGIC_TRAVEL else "spotanim.thrall_magic_travel", MAGIC_DELAY, MAGIC_HEIGHT)
            }
        target.queueHit(npc, delay, HitType.Typeless, damage, NoopNpcHitModifier)
    }

    /** Flight is timed from the thrall's tile to the target's south-west tile, as the game does. */
    private fun projectile(from: Npc, to: Npc, spot: String, delay: Int, startHeight: Int): Int {
        val dist = max(abs(to.coords.x - from.coords.x), abs(to.coords.z - from.coords.z))
        val end = delay + PROJ_FLIGHT_BASE + PROJ_SPEED * dist
        val p =
            ProjAnim(
                spot.asRSCM(RSCMType.SPOTANIM),
                startHeight,
                PROJ_END_HEIGHT,
                delay,
                end,
                PROJ_SLOPE,
                PROJ_START_OFFSET,
                from.slotId + 1,
                to.slotId + 1,
                from.coords,
                to.coords.translate(to.size / 2, to.size / 2),
            )
        worldRepo.projAnim(p)
        return max(1, (end + 29) / 30)
    }

    /** Only an npc the owner attacks (its Attack op, or a spell on it): talking to a lobby npc or opening a chest npc isn't a fight. */
    private fun fightingTarget(owner: Player): Npc? =
        when (val interaction = owner.interaction) {
            is InteractionNpcOp -> interaction.target.takeIf { interaction.op == InteractionOp.Op2 }
            is InteractionNpcT -> interaction.target
            else -> null
        }

    private fun valid(target: Npc, owner: Player): Boolean =
        target.isSlotAssigned &&
            target.visType.hasAttackOp() &&
            target.hitpoints > 0 &&
            target.coords.level == owner.coords.level &&
            max(abs(target.coords.x - owner.coords.x), abs(target.coords.z - owner.coords.z)) <= TARGET_RANGE

    private fun edgeDistance(a: Npc, b: Npc): Int {
        val dx = max(0, max(b.coords.x - (a.coords.x + a.size - 1), a.coords.x - (b.coords.x + b.size - 1)))
        val dz = max(0, max(b.coords.z - (a.coords.z + a.size - 1), a.coords.z - (b.coords.z + b.size - 1)))
        return if (dx == 0 && dz == 0) 0 else max(dx, dz)
    }

    private fun dismiss(thrall: Live, expired: Boolean) {
        live.remove(thrall.owner)
        if (thrall.npc.isSlotAssigned) npcRepo.del(thrall.npc, Int.MAX_VALUE)
        thrall.owner.thrallActive = false
        if (expired) thrall.owner.mes("Your thrall returns to the grave.")
    }

    /**
     * An imp rises with its spawn spotanim on it and its spawn sounds the tick after (tob-recorder: 70 magic imps, the
     * spotanim on all and both sounds on 62; 5 melee, the spotanim and the one sound on all; no ranged imp was seen
     * rising, so its sounds are left out). No imp was seen or heard leaving (65 of 65 go without an animation or sound).
     */
    internal enum class Style(
        val impAttackAnim: String,
        val impSpawnAnim: String,
        val impSounds: List<String>,
        val impSpawnSpot: String,
        val impSpawnSounds: List<String>,
    ) {
        Melee(
            "seq.leagues_6_thrall_imp_melee_attack",
            "seq.leagues_6_thrall_imp_melee_spawn",
            listOf("synth.l6_imp_melee_attack_axe_impact_01", "synth.l6_imp_melee_attack_axe_whoosh_01", "synth.l6_imp_melee_attack_jump_01"),
            "spotanim.leagues_6_thrall_imp_melee_spawn_vfx_spotanim",
            listOf("synth.l6_imp_melee_fire_rock_fall_impact_03"),
        ),
        Ranged(
            "seq.leagues_6_thrall_imp_ranged_attack",
            "seq.leagues_6_thrall_imp_ranged_spawn",
            listOf("synth.l6_imp_ranged_attack_arrow_throw_01", "synth.l6_imp_ranged_attack_jump_01"),
            "spotanim.leagues_6_thrall_imp_ranged_spawn_vfx_spotanim",
            emptyList(),
        ),
        Magic(
            "seq.leagues_6_thrall_imp_magic_attack_02",
            "seq.leagues_6_thrall_imp_magic_spawn",
            listOf("synth.l6_imp_magic_attack_jump_01", "synth.l6_imp_magic_attack_projectile_01"),
            "spotanim.leagues_6_thrall_imp_magic_spawn_vfx_spotanim",
            listOf("synth.l6_imp_mage_spawn_01", "synth.l6_imp_mage_fly_down_spawn_01"),
        ),
    }

    internal enum class Thrall(
        val component: String,
        val spellObj: String,
        val npc: String,
        val style: Style,
        val maxHit: Int,
        val castSpotanim: String,
        val castSound: String,
    ) {
        LesserGhost("resurrect_lesser_ghost", "obj.osb8_monkey_cow", "npc.arceuus_thrall_ghost_lesser", Style.Magic, 1, GHOST_CAST, "synth.resurrect_lesser_ghost_cast_and_fire"),
        LesserSkeleton("resurrect_lesser_skeleton", "obj.osb8_monkey_bob", "npc.arceuus_thrall_skeleton_lesser", Style.Ranged, 1, SKELETON_CAST, "synth.resurrect_lesser_skele_cast_and_fire"),
        LesserZombie("resurrect_lesser_zombie", "obj.osb8_monkey_donie", "npc.arceuus_thrall_zombie_lesser", Style.Melee, 1, ZOMBIE_CAST, "synth.resurrect_lesser_zombiet_cast_and_fire"),
        SuperiorGhost("resurrect_superior_ghost", "obj.osb8_bamboo", "npc.arceuus_thrall_ghost_superior", Style.Magic, 2, GHOST_CAST, "synth.resurrect_superior_ghost_cast_and_fire"),
        SuperiorSkeleton("resurrect_superior_skeleton", "obj.osb8_monkey_unicorn", "npc.arceuus_thrall_skeleton_superior", Style.Ranged, 2, SKELETON_CAST, "synth.resurrect_superior_skele_cast_and_fire"),
        SuperiorZombie("resurrect_superior_zombie", "obj.osb8_monkey_sheep", "npc.arceuus_thrall_zombie_superior", Style.Melee, 2, ZOMBIE_CAST, "synth.resurrect_superior_zombie_cast_and_fire"),
        GreaterGhost("resurrect_greater_ghost", "obj.osb8_monkey_trap", "npc.arceuus_thrall_ghost_greater", Style.Magic, 3, GHOST_CAST, "synth.resurrect_greater_ghost_cast_and_fire"),
        GreaterSkeleton("resurrect_greater_skeleton", "obj.osb8_monkey_aereck", "npc.arceuus_thrall_skeleton_greater", Style.Ranged, 3, SKELETON_CAST, "synth.resurrect_greater_skele_cast_and_fire"),
        GreaterZombie("resurrect_greater_zombie", "obj.osb8_unicorn_horn", "npc.arceuus_thrall_zombie_greater", Style.Melee, 3, ZOMBIE_CAST, "synth.resurrect_greater_zombie_cast_and_fire");

        val impNpc: String
            get() =
                when (this) {
                    LesserGhost -> "npc.thrall_imp_magic_lesser"
                    SuperiorGhost -> "npc.thrall_imp_magic_superior"
                    GreaterGhost -> "npc.thrall_imp_magic_greater"
                    LesserSkeleton -> "npc.thrall_imp_ranged_lesser"
                    SuperiorSkeleton -> "npc.thrall_imp_ranged_superior"
                    GreaterSkeleton -> "npc.thrall_imp_ranged_greater"
                    LesserZombie -> "npc.thrall_imp_melee_lesser"
                    SuperiorZombie -> "npc.thrall_imp_melee_superior"
                    GreaterZombie -> "npc.thrall_imp_melee_greater"
                }

        /** Lesser, superior and greater thralls cost 2, 4 and 6 prayer points to raise. */
        val prayerCost: Int
            get() = maxHit * 2

        val attackAnim: String
            get() =
                when (style) {
                    Style.Magic -> "seq.ghost_update_tendrill_attack_thrall"
                    Style.Ranged -> "seq.skeleton_update_champion_attack_thrall"
                    Style.Melee -> "seq.zombie_update_attack_normal_thrall"
                }

        val spawnAnim: String?
            get() =
                when (style) {
                    Style.Magic -> "seq.ghost_update_thrall_spawn"
                    Style.Ranged -> "seq.skeleton_update_thrall_spawn"
                    Style.Melee -> null
                }
    }

    private companion object {
        const val BOOK = "obj.book_of_the_dead"
        const val CAST_ANIM = "seq.human_spellcast_resurrect"
        const val GHOST_CAST = "spotanim.resurrect_ghost_cast_spotanim"

        /** Their attacks' sounds (the raid recordings: greater ghosts 15,399 of 15,400, greater zombies 1,205 of 1,205). */
        const val GHOST_ATTACK_SOUND = "synth.waterstrike_cast_and_fire"
        const val GHOST_ATTACK_RADIUS = 1
        const val ZOMBIE_ATTACK_SOUND = "synth.zombie_attack"
        const val ZOMBIE_ATTACK_RADIUS = 11
        const val SKELETON_CAST = "spotanim.resurrect_skeleton_cast_spotanim"
        const val ZOMBIE_CAST = "spotanim.resurrect_zombie_cast_spotanim"
        const val COOLDOWN_TICKS = 17
        const val ATTACK_SPEED = 4
        const val FIRST_ATTACK = 2
        const val RANGED_REACH = 6
        const val TARGET_RANGE = 15
        const val TELEPORT_DISTANCE = 12
        const val MAGIC_DELAY = 15
        const val RANGED_DELAY = 57
        const val MAGIC_HEIGHT = 110
        const val RANGED_HEIGHT = 100
        const val PROJ_END_HEIGHT = 124
        const val PROJ_SLOPE = 15
        const val PROJ_START_OFFSET = 32
        const val PROJ_FLIGHT_BASE = 10
        const val PROJ_SPEED = 5
        const val IMP_WHISTLE = "obj.league_6_thrall_contract"
        const val IMP_MAGIC_TRAVEL = "spotanim.leagues_6_thrall_imp_magic_attack_vfx_projanim"
        const val IMP_RANGED_TRAVEL = "spotanim.leagues_6_thrall_imp_ranged_attack_vfx_projanim"
        const val IMP_MAGIC_FLY_SOUND = "synth.l6_imp_magic_attack_projectile_fly_01"
        const val IMP_SOUND_RADIUS = 5

        /** The ranged imp's arrow leaves from 110 (tob-recorder, 244 of 244), the skeleton's from 100. */
        const val IMP_RANGED_HEIGHT = 110
    }
}
