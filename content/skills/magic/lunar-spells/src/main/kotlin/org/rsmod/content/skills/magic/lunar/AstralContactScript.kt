package org.rsmod.content.skills.magic.lunar

import dev.openrune.definition.type.widget.IfEvent
import dev.openrune.types.aconverted.interf.IfButtonOp
import jakarta.inject.Inject
import org.rsmod.annotations.InternalApi
import org.rsmod.api.player.dialogue.mesanims
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.protect.ProtectedAccessLauncher
import org.rsmod.api.player.ui.ifSetEvents
import org.rsmod.api.player.vars.intVarBit
import org.rsmod.api.script.onIfOverlayButton
import org.rsmod.api.script.onIfModalButton
import org.rsmod.game.entity.Player
import org.rsmod.game.queue.WorldQueueList
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

private var Player.lastContact by intVarBit("varbit.lunar_contact_lastid")

/**
 * Astral Contact (Lunar, level 67): opens the "Choose a character" window. On this world the
 * window (drawn by the client from the lunar-spells pack's `lunar_contact_npc_draw` override)
 * lists two contacts, Washer and TM 19 (picked through the list's op 1, by comsub). Picking one pays the runes, gives the cast experience,
 * plays the cast and, once the stall is over, opens a chat with that contact. The right-click option contacts the last
 * one picked straight away.
 */
class AstralContactScript
@Inject
constructor(
    private val caster: LunarCaster,
    private val queues: WorldQueueList,
    private val launcher: ProtectedAccessLauncher,
) : PluginScript() {
    override fun ScriptContext.startup() {
        onIfOverlayButton("component.magic_spellbook:npc_contact") { open(it.op) }
        onIfModalButton(LIST) {
            if (it.op != IfButtonOp.Op1) return@onIfModalButton
            ifClose()
            contact(it.comsub / CHILDREN_PER_CONTACT + 1)
        }
    }

    private suspend fun ProtectedAccess.open(op: IfButtonOp) {
        val spell = caster.spell(SPELL_OBJ) ?: return
        if (!caster.canCast(player, spell)) {
            return
        }
        if (op != IfButtonOp.Op1 && Contact.of(player.lastContact) != null) {
            contact(player.lastContact)
            return
        }
        ifOpenMainModal(INTERFACE)
        player.ifSetEvents(LIST, 0 until Contact.entries.size * CHILDREN_PER_CONTACT, IfEvent.Op1)
    }

    @OptIn(InternalApi::class)
    private suspend fun ProtectedAccess.contact(id: Int) {
        val contact = Contact.of(id) ?: return
        val spell = caster.spell(SPELL_OBJ) ?: return
        if (!caster.cast(player, spell, xp = false)) {
            return
        }
        player.lastContact = contact.id
        anim(CAST_ANIM)
        spotanim(CAST_SPOTANIM, height = 92)
        player.stall(CONTACT_STALL, holdPath = false)
        // no delay here, so the cast tick's own action still goes off; the chat opens as the stall ends
        val p = player
        queues.add(CONTACT_STALL) {
            if (p.isSlotAssigned) {
                caster.castXp(p, spell)
                launcher.launchLenient(p) { startDialogue { chatNpcSpecific(contact.title, contact.head, mesanims.neutral, contact.line) } }
            }
        }
    }

    /** The ids match the contact ids the client override sends back. */
    private enum class Contact(val id: Int, val title: String, val head: String, val line: String) {
        Washer(1, "Washer", "npc.honest_jimmy", "Fuck off"),
        Tm19(2, "TM 19", "npc.rcu_zammy_mage2", "Report bugs to Caps lock13 on discord");

        companion object {
            fun of(id: Int): Contact? = entries.firstOrNull { it.id == id }
        }
    }

    private companion object {
        const val SPELL_OBJ = "obj.67_npc_contact"
        const val INTERFACE = "interface.lunar_contact_npc"
        const val LIST = "component.lunar_contact_npc:scrolllayer"
        const val CHILDREN_PER_CONTACT = 3
        const val CAST_ANIM = "seq.lunar_human_magic_summon2"
        const val CAST_SPOTANIM = "spotanim.quest_lunar_magic_flax_strim"
    }
}
