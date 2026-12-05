package org.rsmod.content.raids.tob.lobby

import jakarta.inject.Inject
import org.rsmod.api.repo.obj.ObjRepository
import org.rsmod.api.script.onOpHeld1
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * The beaten book, from the For Fun supplies (the owner's recording, 12/5): Read keeps the book and turns up a slip of
 * paper, dropped at your feet when your inventory is full - a ground item to red-click over and over when labbing. The
 * slip reads as the owner wants.
 */
class BeatenBook @Inject constructor(private val objRepo: ObjRepository) : PluginScript() {
    override fun ScriptContext.startup() {
        onOpHeld1(BOOK) {
            mes("The book has two parts; an introduction and an instruction section.")
            val kept = invAddOrDrop(objRepo, SLIP)
            mesboxNp(if (kept) FOUND else FELL)
        }
        onOpHeld1(SLIP) { mesboxNp(SLIP_TEXT) }
    }

    private companion object {
        const val BOOK = "obj.elemental_workshop_helm_book"
        const val SLIP = "obj.elemental_workshop_2_note"
        const val FOUND = "You find a slip of paper that has been used for a bookmark."
        const val FELL = "You find a slip of paper that has been used for a bookmark. It falls to the floor."
        const val SLIP_TEXT = "Read this if you're ***"
    }
}
