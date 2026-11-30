package org.rsmod.content.raids.tob.lobby

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.rsmod.api.combat.commons.magic.Spellbook
import org.rsmod.content.raids.tob.solo.GroupSettings
import org.rsmod.content.raids.tob.solo.NyloRole
import org.rsmod.content.raids.tob.solo.SeatBook

class TeamSetupsTest {
    private fun gear(book: Spellbook) = GearSetup(List(GearSetup.WORN) { null }, List(GearSetup.PACK) { null }, book)

    @Test
    fun `a five's roles, books, settings and saved seats round-trip`() {
        val setup =
            TeamSetup(
                listOf(
                    TeamSeat(NyloRole.Mage, SeatBook.LunarSwap, gear(Spellbook.Lunars)),
                    TeamSeat(NyloRole.Freezer, SeatBook.Standard, gear(Spellbook.Ancients)),
                    TeamSeat(NyloRole.Ranger, SeatBook.Standard, null),
                    TeamSeat(NyloRole.Melee, SeatBook.Standard, gear(Spellbook.Arceuus)),
                    TeamSeat(NyloRole.Melee, SeatBook.LunarSwap, gear(Spellbook.Standard)),
                ),
                GroupSettings(noDeaths = true, infiniteSpec = true, nyloWaveLabels = false),
            )
        val back = TeamSetups.unpack(TeamSetups.packConfig(setup), TeamSetups.packSeats(setup)) { _, book -> gear(book) }
        assertEquals(setup, back)
    }

    @Test
    fun `an empty slot reads as nothing`() {
        assertNull(TeamSetups.unpack(0, 0) { _, book -> gear(book) })
    }

    @Test
    fun `each scale has its own three slots`() {
        assertEquals(listOf(0, 1, 2, 3, 6, 9, 11), listOf(TeamSetups.index(2, 0), TeamSetups.index(2, 1), TeamSetups.index(2, 2), TeamSetups.index(3, 0), TeamSetups.index(4, 0), TeamSetups.index(5, 0), TeamSetups.index(5, 2)))
        assertThrows<IllegalArgumentException> { TeamSetups.index(1, 0) }
        assertThrows<IllegalArgumentException> { TeamSetups.index(3, 3) }
    }
}
