package org.rsmod.content.interfaces.spellbook.tab

import dev.openrune.definition.type.widget.IfEvent
import dev.openrune.rscm.RSCM
import dev.openrune.rscm.RSCMType
import jakarta.inject.Inject
import dev.openrune.types.aconverted.interf.IfButtonOp
import org.rsmod.api.combat.manager.PracticeSpellTargets
import org.rsmod.api.player.output.ClientScripts
import org.rsmod.api.player.output.soundSynth
import org.rsmod.api.player.ui.ifSetEvents
import org.rsmod.api.player.vars.boolVarBit
import org.rsmod.api.script.onIfOpen
import org.rsmod.api.script.onIfOverlayButton
import org.rsmod.api.spells.MagicSpellRegistry
import org.rsmod.game.entity.Player
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

class MagicTabFilterScript @Inject constructor(private val spells: MagicSpellRegistry) : PluginScript() {

    override fun ScriptContext.startup() {
        onIfOpen("interface.magic_spellbook") { player.onTabOpen() }

        onIfOverlayButton("component.magic_spellbook:filtermenu") {
            player.toggleFilter(it.comsub)
        }

        onIfOverlayButton("component.toplevel_osrs_stretch:stone6") { player.selectStoneOp(it.op) }
    }

    private fun Player.onTabOpen() {
        ifSetEvents("component.magic_spellbook:filtermenu", 0..6, IfEvent.Op1)
        if (PracticeSpellTargets.enabled) aimAtAnyone()
    }

    /**
     * Every spell that's cast on something (Telegrab, Superheat...) can be aimed at a player or an npc too, for the
     * practice targets. Ones cast straight from the book (Vengeance, Spellbook Swap, teleports) stay as they are.
     */
    private fun Player.aimAtAnyone() {
        for (spell in spells.allSpells()) {
            val static = spell.component.events.toLong()
            if (static and ANY_TARGET == 0L || static and TARGETS == TARGETS) continue
            val name = RSCM.getReverseMapping(RSCMType.COMPONENT, spell.component.packed)
            val events = IfEvent.entries.filter { static and it.bitmask != 0L }.map { V1_OPS[it] ?: it } +
                IfEvent.TgtNpc + IfEvent.TgtPlayer
            ifSetEvents(name, -1..-1, *events.toTypedArray())
        }
    }

    private companion object {
        val TARGETS = IfEvent.TgtNpc.bitmask or IfEvent.TgtPlayer.bitmask

        /**
         * The cache's events carry a spell's ops in the old low bits; the client only sends an op set in the new ones,
         * so overriding with the old bits left Humidify's Cast doing nothing.
         */
        val V1_OPS = mapOf(
            IfEvent.DeprecatedOp1 to IfEvent.Op1,
            IfEvent.DeprecatedOp2 to IfEvent.Op2,
            IfEvent.DeprecatedOp3 to IfEvent.Op3,
            IfEvent.DeprecatedOp4 to IfEvent.Op4,
            IfEvent.DeprecatedOp5 to IfEvent.Op5,
            IfEvent.DeprecatedOp6 to IfEvent.Op6,
            IfEvent.DeprecatedOp7 to IfEvent.Op7,
            IfEvent.DeprecatedOp8 to IfEvent.Op8,
            IfEvent.DeprecatedOp9 to IfEvent.Op9,
            IfEvent.DeprecatedOp10 to IfEvent.Op10,
        )
        val ANY_TARGET = IfEvent.TgtObj.bitmask or IfEvent.TgtNpc.bitmask or IfEvent.TgtLoc.bitmask or
            IfEvent.TgtPlayer.bitmask or IfEvent.TgtInv.bitmask or IfEvent.TgtCom.bitmask
    }

    private fun Player.selectStoneOp(op: IfButtonOp) {
        if (op != IfButtonOp.Op2) {
            return
        }
        hideFilterButton = !hideFilterButton
        ClientScripts.toplevelSidebuttonSwitch(this, 6)
        soundSynth("synth.interface_select1")
    }

    private fun Player.toggleFilter(comsub: Int) {
        when (comsub) {
            0 -> showCombatSpells = !showCombatSpells
            1 -> showTeleportSpells = !showTeleportSpells
            2 -> showUtilitySpells = !showUtilitySpells
            3 -> showLackLevelSpells = !showLackLevelSpells
            4 -> showLackRuneSpells = !showLackRuneSpells
            5 -> showWithoutReq = !showWithoutReq
            6 -> showResized = !showResized
            else -> throw IllegalStateException("Unhandled comsub: $comsub")
        }
    }
}

private var Player.hideFilterButton by boolVarBit("varbit.magic_spellbook_hidefilterbutton")

private var Player.showCombatSpells by boolVarBit("varbit.magic_filter_blockcombat")
private var Player.showTeleportSpells by boolVarBit("varbit.magic_filter_blockteleport")
private var Player.showUtilitySpells by boolVarBit("varbit.magic_filter_blockutility")
private var Player.showLackRuneSpells by boolVarBit("varbit.magic_filter_blocklackrunes")
private var Player.showLackLevelSpells by boolVarBit("varbit.magic_filter_blocklacklevel")
private var Player.showWithoutReq by boolVarBit("varbit.magic_filter_blocklocked")
private var Player.showResized by boolVarBit("varbit.magic_spellbook_blockresizing")
