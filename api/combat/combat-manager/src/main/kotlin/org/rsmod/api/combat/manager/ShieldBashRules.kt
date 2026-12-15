package org.rsmod.api.combat.manager

import java.util.concurrent.CopyOnWriteArrayList
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player

/** Npcs a Dinh's bulwark Shield Bash can't take as one of its extra targets, set by the content that knows (a Nylocas still in its lane). */
public object ShieldBashRules {
    private val blocks = CopyOnWriteArrayList<(Player, Npc) -> Boolean>()

    public fun add(block: (Player, Npc) -> Boolean) {
        blocks += block
    }

    public fun blocked(player: Player, npc: Npc): Boolean = blocks.any { it(player, npc) }
}
