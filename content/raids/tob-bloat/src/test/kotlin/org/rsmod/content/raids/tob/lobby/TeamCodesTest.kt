@file:OptIn(dev.openrune.types.util.UncheckedType::class)

package org.rsmod.content.raids.tob.lobby

import java.nio.file.Files
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.rsmod.api.combat.commons.magic.Spellbook
import org.rsmod.content.raids.tob.solo.GroupSettings
import org.rsmod.content.raids.tob.solo.NyloRole
import org.rsmod.content.raids.tob.solo.SeatBook
import org.rsmod.content.raids.tob.solo.TobRoom
import org.rsmod.game.inv.InvObj

class TeamCodesTest {
    private fun gear(book: Spellbook, vararg slots: Pair<Int, InvObj>): GearSetup {
        val all = MutableList<InvObj?>(GearSetup.SIZE) { null }
        for ((i, o) in slots) all[i] = o
        return GearSetup(all.take(GearSetup.WORN), all.drop(GearSetup.WORN), book)
    }

    private val team =
        TeamSetup(
            listOf(
                TeamSeat(NyloRole.Mage, SeatBook.LunarSwap, gear(Spellbook.Ancients, 0 to InvObj(21018, 1), 14 to InvObj(560, 500))),
                TeamSeat(NyloRole.Ranger, SeatBook.Standard, null),
                TeamSeat(NyloRole.Melee, SeatBook.Standard, gear(Spellbook.Standard, 3 to InvObj(22325, 1))),
            ),
            GroupSettings(noDeaths = true),
            rooms = mapOf(TobRoom.NYLOCAS to listOf(null, gear(Spellbook.Lunars, 20 to InvObj(6685, 1)), null)),
            moves = listOf(TeamMove(TobRoom.NYLOCAS, 0, 2, 560, 250), TeamMove(TobRoom.XARPUS, 2, TeamMove.DROP, 22325, 1), TeamMove(TobRoom.VERZIK, TeamMove.DROP, 2, 22325, 1)),
            pouches = mapOf(0 to listOf(listOf(InvObj(565, 100), null, InvObj(560, 2000), null), emptyList(), emptyList())),
            name = "4s | standard",
            desc = "Mage freezes",
            kind = 1,
        )

    @Test
    fun `a whole team reads back from its code, items, trades, drops and pick-ups included`() {
        val dir = Files.createTempDirectory("codes").toFile()
        val code = TeamCodes.export(team.copy(saved = 99, fav = true), dir)
        val back = TeamCodes.import(code.lowercase(), dir)!!
        assertEquals(team.copy(name = "4s / standard", pouches = mapOf(0 to listOf(listOf(InvObj(565, 100), null, InvObj(560, 2000), null), emptyList(), emptyList()))), back)
        assertEquals(code, TeamCodes.export(back.copy(name = team.name), dir))
    }

    @Test
    fun `an unknown or malformed code is nothing`() {
        val dir = Files.createTempDirectory("codes").toFile()
        assertNull(TeamCodes.import("ZZZZZZ", dir))
        assertNull(TeamCodes.import("../../etc", dir))
    }
}
