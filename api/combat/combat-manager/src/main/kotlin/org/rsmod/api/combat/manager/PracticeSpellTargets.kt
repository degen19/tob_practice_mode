package org.rsmod.api.combat.manager

import org.rsmod.api.combat.commons.magic.MagicSpell
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.PathingEntity
import org.rsmod.game.entity.Player

/**
 * Players and npcs a spell can be cast on for practice where they can't be attacked (a content module sets them, e.g.
 * the bots and vyrewatch of a raid lobby): the cast goes off and costs its runes, and a spell lands for nothing - no
 * damage, no hitsplat, no retaliation - with no PvP state either side.
 */
public object PracticeSpellTargets {
    /** Some module has practice targets: the spellbook lets every spell be aimed at players and npcs. */
    @Volatile public var enabled: Boolean = false

    @Volatile public var test: (caster: Player, target: Player) -> Boolean = { _, _ -> false }

    @Volatile public var testNpc: (caster: Player, target: Npc) -> Boolean = { _, _ -> false }

    /** Called once a practice cast on [target] has gone off. */
    @Volatile public var cast: (caster: Player, target: Player, spell: MagicSpell) -> Unit = { _, _, _ -> }

    public fun takes(caster: Player, target: PathingEntity): Boolean =
        when (target) {
            is Player -> test(caster, target)
            is Npc -> testNpc(caster, target)
        }
}
