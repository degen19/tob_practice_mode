package org.rsmod.content.other.trading

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TradeMovesTest {
    private val stacking = Stacking { it == COINS || it == NOTED }

    private fun slots(vararg items: Item?): ArraySlots = ArraySlots(Array(28) { items.getOrNull(it) })

    private fun total(id: Int, vararg containers: Slots): Long =
        containers.sumOf { c -> (0 until c.size).sumOf { s -> c[s]?.takeIf { it.id == id }?.count?.toLong() ?: 0L } }

    @Test
    fun `offering a stack moves exactly that many and nothing more`() {
        val inv = slots(Item(COINS, 1_000))
        val offer = slots()
        assertEquals(400, TradeMoves.move(inv, 0, COINS, 400, offer, stacking))
        assertEquals(600, inv[0]?.count)
        assertEquals(400, offer[0]?.count)
        assertEquals(400, TradeMoves.move(inv, 0, COINS, 400, offer, stacking))
        assertEquals(800, offer[0]?.count)
        assertEquals(1_000L, total(COINS, inv, offer))
    }

    @Test
    fun `offer all of a stack empties the slot`() {
        val inv = slots(Item(COINS, 50))
        val offer = slots()
        assertEquals(50, TradeMoves.move(inv, 0, COINS, Int.MAX_VALUE, offer, stacking))
        assertNull(inv[0])
        assertEquals(50, offer[0]?.count)
    }

    @Test
    fun `non-stackables move one slot each, clicked slot first`() {
        val inv = slots(Item(SHARK, 1), Item(LOBSTER, 1), Item(SHARK, 1), Item(SHARK, 1))
        val offer = slots()
        assertEquals(2, TradeMoves.move(inv, 2, SHARK, 2, offer, stacking))
        assertNull(inv[2])
        assertNull(inv[0])
        assertEquals(SHARK, inv[3]?.id)
        assertEquals(LOBSTER, inv[1]?.id)
        assertEquals(3L, total(SHARK, inv, offer))
    }

    @Test
    fun `a full offer takes nothing more and the item stays put`() {
        val inv = slots(Item(SHARK, 1))
        val offer = ArraySlots(Array(28) { Item(LOBSTER, 1) })
        assertEquals(0, TradeMoves.move(inv, 0, SHARK, 1, offer, stacking))
        assertEquals(SHARK, inv[0]?.id)
    }

    @Test
    fun `a stack offered past max int only moves what fits`() {
        val inv = slots(Item(COINS, 100))
        val offer = slots(Item(COINS, Int.MAX_VALUE - 30))
        assertEquals(30, TradeMoves.move(inv, 0, COINS, 100, offer, stacking))
        assertEquals(Int.MAX_VALUE, offer[0]?.count)
        assertEquals(70, inv[0]?.count)
        assertEquals(0, TradeMoves.move(inv, 0, COINS, 100, offer, stacking))
        assertEquals(Int.MAX_VALUE.toLong() + 70, total(COINS, inv, offer))
    }

    @Test
    fun `a click on a slot whose item changed does nothing`() {
        val inv = slots(Item(LOBSTER, 1))
        val offer = slots()
        assertEquals(0, TradeMoves.move(inv, 0, SHARK, 1, offer, stacking))
        assertEquals(0, TradeMoves.move(inv, 5, SHARK, 1, offer, stacking))
        assertEquals(LOBSTER, inv[0]?.id)
        assertEquals(0, TradeMoves.freeSlots(offer).let { 28 - it })
    }

    @Test
    fun `the same click twice moves once per click and never goes negative`() {
        val inv = slots(Item(COINS, 10))
        val offer = slots()
        assertEquals(10, TradeMoves.move(inv, 0, COINS, 10, offer, stacking))
        assertEquals(0, TradeMoves.move(inv, 0, COINS, 10, offer, stacking))
        assertEquals(10L, total(COINS, inv, offer))
    }

    @Test
    fun `stacks with different vars stay apart`() {
        val inv = slots(Item(NOTED, 5, vars = 1))
        val offer = slots(Item(NOTED, 5, vars = 2))
        assertEquals(5, TradeMoves.move(inv, 0, NOTED, 5, offer, stacking))
        assertEquals(5, offer[0]?.count)
        assertEquals(5, offer[1]?.count)
        assertEquals(1, offer[1]?.vars)
    }

    @Test
    fun `completing swaps both offers and every item is accounted for`() {
        val aInv = slots(Item(COINS, 500))
        val aOffer = slots(Item(SHARK, 1), Item(SHARK, 1))
        val bInv = slots(Item(COINS, 7))
        val bOffer = slots(Item(COINS, 1_000))
        assertEquals(TradeResult.Done, TradeMoves.complete(aInv, aOffer, bInv, bOffer, stacking))
        assertEquals(1_500, aInv[0]?.count)
        assertEquals(2L, total(SHARK, bInv))
        assertEquals(7L, total(COINS, bInv))
        assertEquals(28, TradeMoves.freeSlots(aOffer))
        assertEquals(28, TradeMoves.freeSlots(bOffer))
        assertEquals(1_507L, total(COINS, aInv, aOffer, bInv, bOffer))
    }

    @Test
    fun `no room on either side rolls the whole trade back`() {
        val aInv = ArraySlots(Array(28) { Item(LOBSTER, 1) })
        val aOffer = slots()
        val bInv = slots()
        val bOffer = slots(Item(SHARK, 1))
        assertEquals(TradeResult.FirstFull, TradeMoves.complete(aInv, aOffer, bInv, bOffer, stacking))
        assertEquals(SHARK, bOffer[0]?.id)
        assertEquals(28L, total(LOBSTER, aInv))
        assertEquals(0L, total(SHARK, aInv, bInv))

        val cInv = slots()
        val cOffer = ArraySlots(Array(28) { Item(LOBSTER, 1) })
        val dInv = ArraySlots(Array(28) { if (it < 27) Item(SHARK, 1) else null })
        val dOffer = slots()
        assertEquals(TradeResult.SecondFull, TradeMoves.complete(cInv, cOffer, dInv, dOffer, stacking))
        assertEquals(28L, total(LOBSTER, cOffer))
        assertEquals(0L, total(LOBSTER, cInv, dInv))
    }

    @Test
    fun `a stack that would pass max int on arrival rolls the trade back`() {
        val aInv = slots(Item(COINS, Int.MAX_VALUE - 5))
        val aOffer = slots()
        val bInv = slots()
        val bOffer = slots(Item(COINS, 10))
        assertEquals(TradeResult.FirstFull, TradeMoves.complete(aInv, aOffer, bInv, bOffer, stacking))
        assertEquals(Int.MAX_VALUE - 5, aInv[0]?.count)
        assertEquals(10, bOffer[0]?.count)
    }

    @Test
    fun `receiving into slots freed by your own offer works`() {
        val aInv = slots()
        val aOffer = ArraySlots(Array(28) { Item(LOBSTER, 1) })
        val bInv = ArraySlots(Array(28) { null })
        val bOffer = ArraySlots(Array(28) { Item(SHARK, 1) })
        assertEquals(TradeResult.Done, TradeMoves.complete(aInv, aOffer, bInv, bOffer, stacking))
        assertEquals(28L, total(SHARK, aInv))
        assertEquals(28L, total(LOBSTER, bInv))
    }

    @Test
    fun `giving an offer back returns everything, and hands back what doesn't fit`() {
        val inv = slots(Item(COINS, 3))
        val offer = slots(Item(COINS, 7), Item(SHARK, 1))
        assertTrue(TradeMoves.giveBack(offer, inv, stacking).isEmpty())
        assertEquals(10, inv[0]?.count)
        assertEquals(1L, total(SHARK, inv))
        assertEquals(28, TradeMoves.freeSlots(offer))

        val full = ArraySlots(Array(28) { Item(LOBSTER, 1) })
        val left = TradeMoves.giveBack(slots(Item(SHARK, 1)), full, stacking)
        assertEquals(listOf(Item(SHARK, 1)), left)
    }

    private companion object {
        const val COINS = 995
        const val NOTED = 386
        const val SHARK = 385
        const val LOBSTER = 379
    }
}
