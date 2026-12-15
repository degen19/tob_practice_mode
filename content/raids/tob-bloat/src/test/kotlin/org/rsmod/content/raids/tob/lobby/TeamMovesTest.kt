@file:OptIn(dev.openrune.types.util.UncheckedType::class)

package org.rsmod.content.raids.tob.lobby

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.rsmod.content.raids.tob.solo.TobRoom
import org.rsmod.game.inv.InvObj

class TeamMovesTest {
    private val claws = 13652
    private val runes = 560

    private fun total(vararg slots: Array<InvObj?>, obj: Int): Long = slots.sumOf { s -> s.filterNotNull().filter { it.id == obj }.sumOf { it.count.toLong() } }

    @Test
    fun `a handed item leaves the giver and reaches the taker`() {
        val pack = arrayOfNulls<InvObj>(28).also { it[3] = InvObj(claws, 1) }
        val worn = arrayOfNulls<InvObj>(14)
        val taker = arrayOfNulls<InvObj>(28)
        val item = TeamMoves.take(pack, worn, claws, 1)!!
        assertNull(TeamMoves.put(taker, item, stackable = false))
        assertEquals(0, total(pack, worn, obj = claws))
        assertEquals(1, total(taker, obj = claws))
    }

    @Test
    fun `a worn item is taken when the pack has none`() {
        val pack = arrayOfNulls<InvObj>(28)
        val worn = arrayOfNulls<InvObj>(14).also { it[3] = InvObj(claws, 1) }
        assertEquals(InvObj(claws, 1), TeamMoves.take(pack, worn, claws, 1))
        assertNull(worn[3])
    }

    @Test
    fun `a giver without the item gives nothing`() {
        val pack = arrayOfNulls<InvObj>(28).also { it[0] = InvObj(runes, 50) }
        assertNull(TeamMoves.take(pack, arrayOfNulls(14), claws, 1))
        assertEquals(InvObj(runes, 50), pack[0])
    }

    @Test
    fun `only what the giver has is taken`() {
        val pack = arrayOfNulls<InvObj>(28).also { it[0] = InvObj(runes, 30) }
        assertEquals(InvObj(runes, 30), TeamMoves.take(pack, arrayOfNulls(14), runes, 100))
        assertNull(pack[0])
    }

    @Test
    fun `a full taker hands the whole item back to be dropped`() {
        val taker = Array<InvObj?>(28) { InvObj(995 + it, 1) }
        val before = taker.copyOf()
        assertEquals(InvObj(claws, 1), TeamMoves.put(taker, InvObj(claws, 1), stackable = false))
        assertEquals(before.toList(), taker.toList())
    }

    @Test
    fun `stacks stop at Int MAX_VALUE and the rest comes back`() {
        val taker = arrayOfNulls<InvObj>(28).also { it[0] = InvObj(runes, Int.MAX_VALUE - 10) }
        val rest = TeamMoves.put(taker, InvObj(runes, 25), stackable = true)
        assertEquals(InvObj(runes, Int.MAX_VALUE), taker[0])
        assertEquals(InvObj(runes, 15), rest)
        assertEquals(Int.MAX_VALUE.toLong() + 15, total(taker, obj = runes) + rest!!.count)
    }

    @Test
    fun `unstackables fill free slots one each and the rest comes back`() {
        val taker = Array<InvObj?>(28) { if (it < 26) InvObj(995 + it, 1) else null }
        val rest = TeamMoves.put(taker, InvObj(claws, 3), stackable = false)
        assertEquals(2, total(taker, obj = claws))
        assertEquals(InvObj(claws, 1), rest)
    }

    @Test
    fun `a trade or drop round-trips as a stored obj`() {
        val move = TeamMove(TobRoom.NYLOCAS, 2, TeamMove.DROP, claws, 1)
        assertEquals(move, TeamSetups.unpackMove(TeamSetups.packMove(move)))
        val stack = TeamMove(TobRoom.VERZIK, 4, 0, runes, 4_000_000)
        assertEquals(stack, TeamSetups.unpackMove(TeamSetups.packMove(stack)))
    }
}
