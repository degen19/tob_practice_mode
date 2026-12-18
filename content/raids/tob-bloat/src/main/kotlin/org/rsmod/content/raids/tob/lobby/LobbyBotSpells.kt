package org.rsmod.content.raids.tob.lobby

import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import jakarta.inject.Inject
import java.util.WeakHashMap
import org.rsmod.api.combat.commons.CombatAttack
import org.rsmod.api.combat.commons.magic.MagicSpell
import org.rsmod.api.combat.commons.magic.MagicSpellType
import org.rsmod.api.combat.commons.magic.Spellbook
import org.rsmod.api.combat.manager.MagicRuneManager
import org.rsmod.api.combat.manager.MagicRuneManager.CastResult
import org.rsmod.api.combat.manager.PracticeSpellTargets
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.righthand
import org.rsmod.api.random.GameRandom
import org.rsmod.api.script.onApNpcT
import org.rsmod.api.spells.MagicSpellRegistry
import org.rsmod.api.spells.attack.SpellAttackRegistry
import org.rsmod.api.spells.attack.attack
import org.rsmod.content.raids.tob.solo.SoloRaids
import org.rsmod.game.MapClock
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.PathingEntity
import org.rsmod.game.entity.Player
import org.rsmod.game.queue.WorldQueueList
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * Spells on the lobby's bots and the rooms' vyrewatch (a way back to the Lunars after a Spellbook Swap, or just for
 * fun): any spell goes off and costs its runes, and an attack lands for nothing - no damage, no hitsplat, no freeze worth
 * the name on anyone who matters - while a Tele Other or Telekinetic Grab sends no one anywhere. Each answers with a line
 * (and a bot with an emote) that fits what hit it. The player-only build has no bots, so there it's just the vyrewatch.
 */
class LobbyBotSpells
@Inject
constructor(
    private val raids: SoloRaids,
    private val clock: MapClock,
    private val random: GameRandom,
    private val queues: WorldQueueList,
    private val spells: MagicSpellRegistry,
    private val spellAttacks: SpellAttackRegistry,
    private val runes: MagicRuneManager,
) : PluginScript() {
    private val spokeAt = WeakHashMap<PathingEntity, Int>()
    private val vyreId = VYREWATCH.asRSCM(RSCMType.NPC)

    override fun ScriptContext.startup() {
        PracticeSpellTargets.enabled = true
        // the lobby's bots shrug off poison, venom and burns (the vyrewatch: its npc params)
        org.rsmod.api.player.StatusImmunity.player = { p -> raids.bots?.isBot(p) == true && raids.inLobby(p) }
        PracticeSpellTargets.test = { caster, target -> raids.bots?.isBot(target) == true && raids.inLobby(caster) && raids.inLobby(target) }
        PracticeSpellTargets.testNpc = { _, target -> target.id == vyreId }
        PracticeSpellTargets.cast = { _, target, spell -> retort(target, spell) }
        val vyre = ServerCacheManager.getNpc(vyreId) ?: return
        val seen = HashSet<Int>()
        for (spell in spells.allSpells()) {
            if (seen.add(spell.component.packed)) onApNpcT(vyre, spell.component) { castOn(it.npc, spell) }
        }
    }

    private suspend fun ProtectedAccess.castOn(npc: Npc, spell: MagicSpell) {
        if (!runes.canCastSpell(player, spell)) return
        val attack = spellAttacks[RSCM.getReverseMapping(RSCMType.OBJ, spell.obj.id)]
        if (spell.type == MagicSpellType.Combat && spell.spellbook != Spellbook.Lunars && attack != null) {
            attack.attack(this, npc, CombatAttack.Spell(player.righthand, spell, false))
        } else {
            if (runes.attemptCast(player, spell) !is CastResult.Success) return
            faceEntitySquare(npc)
            anim(if (spell.type == MagicSpellType.Teleport) TELE_OTHER_SEQ else CAST_SEQ)
            if (spell.type == MagicSpellType.Teleport) spotanim(TELE_OTHER_SPOT, height = 92)
        }
        retort(npc, spell)
    }

    /** As the spell lands: a line for what hit them, and a bot does the emote that goes with it. */
    private fun retort(target: PathingEntity, spell: MagicSpell) {
        val last = spokeAt[target]
        if (last != null && clock.cycle - last < QUIET_TICKS) return
        spokeAt[target] = clock.cycle
        val lines = theme(spell.name.lowercase())
        val (line, emote) = lines[random.of(lines.size)]
        queues.add(LANDS) {
            when (target) {
                is Player -> if (target.isSlotAssigned) {
                    target.say(line)
                    target.anim(emote)
                }
                is Npc -> if (target.isSlotAssigned) target.say(line)
            }
        }
    }

    private fun theme(name: String): List<Pair<String, String>> =
        THEMES.firstOrNull { (words, _) -> words.any { it in name } }?.second ?: GENERIC

    private companion object {
        const val VYREWATCH = "npc.tob_lobby_vyrewatch"
        const val CAST_SEQ = "seq.human_casting"
        const val TELE_OTHER_SEQ = "seq.human_teleport_other_casting"
        const val TELE_OTHER_SPOT = "spotanim.teleport_other_casting"
        const val LANDS = 2
        const val QUIET_TICKS = 4

        const val ANGRY = "seq.emote_angry"
        const val BECKON = "seq.emote_beckon"
        const val CRY = "seq.emote_cry"
        const val THINK = "seq.emote_think"
        const val LAUGH = "seq.emote_laugh"
        const val SCARED = "seq.terrified_emote"

        val GENERIC =
            listOf(
                "The hell was that for?" to ANGRY,
                "Rude." to ANGRY,
                "Oi! Come here and say that." to BECKON,
                "That tickled." to LAUGH,
                "Was that supposed to hurt?" to LAUGH,
                "What was that?" to THINK,
                "Did something just happen?" to THINK,
                "Why would you do that to me?" to CRY,
                "I thought we were friends..." to CRY,
            )

        val THEMES =
            listOf(
                listOf("ice") to listOf(
                    "Winter already?" to SCARED,
                    "B-b-brr! Who left the door open?" to SCARED,
                    "I can't feel my toes!" to SCARED,
                    "Is it Christmas?" to SCARED,
                ),
                listOf("fire", "flames") to listOf(
                    "HOT IN! SO HOT IN HERE!" to ANGRY,
                    "Is something burning? Oh. It's me." to CRY,
                    "Bit toasty, innit?" to LAUGH,
                    "Who turned the heating up?" to THINK,
                ),
                listOf("wind", "air") to listOf(
                    "Nice breezy day!" to LAUGH,
                    "Was that a draught?" to THINK,
                    "My hair! You've ruined my hair!" to CRY,
                    "Shut the window, will you?" to ANGRY,
                ),
                listOf("water") to listOf(
                    "I just got changed!" to CRY,
                    "Is it raining?" to THINK,
                    "Thanks, I needed a bath." to LAUGH,
                    "Now I'm all wet. Come here." to BECKON,
                ),
                listOf("earth") to listOf(
                    "Who's throwing mud?" to ANGRY,
                    "There's dirt in my boots now." to CRY,
                    "Was that a pebble?" to THINK,
                    "Rocks? That's all you've got?" to BECKON,
                ),
                listOf("blood") to listOf(
                    "Did you just drink my blood?" to THINK,
                    "Get your own blood!" to ANGRY,
                    "Hey, I was using that!" to LAUGH,
                    "Ow, my life force!" to CRY,
                ),
                listOf("smoke") to listOf(
                    "*cough* Who's smoking?" to ANGRY,
                    "Is something on fire? *cough*" to THINK,
                    "Take it outside!" to ANGRY,
                    "I can't see a thing!" to CRY,
                ),
                listOf("shadow") to listOf(
                    "Who turned the lights off?" to THINK,
                    "Spooky. Not." to LAUGH,
                    "I'm scared of the dark!" to SCARED,
                ),
                listOf("tele other", "teleother", "teleport") to listOf(
                    "I'm not going anywhere." to LAUGH,
                    "Nice try. I live here." to BECKON,
                    "No thanks, I've seen Lumbridge." to THINK,
                ),
                listOf("telekinetic", "telegrab", "grab") to listOf(
                    "Hands off!" to ANGRY,
                    "Hey! That's mine!" to ANGRY,
                    "Were you trying to pick me up?" to LAUGH,
                ),
                listOf("bind", "snare", "entangle", "grasp") to listOf(
                    "I can't move my legs! Oh wait, I can." to LAUGH,
                    "Roots? Really?" to THINK,
                ),
                listOf("vengeance", "heal other", "energy transfer") to listOf(
                    "Thanks? I guess?" to THINK,
                    "Aw, you do care!" to LAUGH,
                ),
            )
    }
}
