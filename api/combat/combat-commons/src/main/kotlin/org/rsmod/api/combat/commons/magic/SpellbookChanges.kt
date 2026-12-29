package org.rsmod.api.combat.commons.magic

import java.util.concurrent.CopyOnWriteArrayList
import org.rsmod.game.entity.Player

/** Told whenever a player's spellbook changes, whoever changed it, so open interfaces can follow. */
public object SpellbookChanges {
    private val listeners = CopyOnWriteArrayList<(Player, Spellbook) -> Unit>()

    public fun add(listener: (Player, Spellbook) -> Unit) {
        listeners += listener
    }

    public fun changed(player: Player, current: Spellbook) {
        for (listener in listeners) listener(player, current)
    }
}
