package org.rsmod.content.other.trading

public data class Item(val id: Int, val count: Int, val vars: Int = 0)

public interface Slots {
    public val size: Int

    public operator fun get(slot: Int): Item?

    public operator fun set(slot: Int, item: Item?)
}

public fun interface Stacking {
    public fun stacks(id: Int): Boolean
}

public enum class TradeResult {
    Done,
    FirstFull,
    SecondFull,
}

/**
 * Every way an item moves in a trade. Each move either happens whole or stops at the last item that fits, so nothing
 * is made or lost: what leaves one container is exactly what arrives in the other.
 */
public object TradeMoves {
    /**
     * Moves up to [amount] of [id] from [from], starting at [slot], into [to]. A stackable moves out of that one slot;
     * anything else moves one slot at a time from [slot] and then the other slots holding it. Returns how many moved.
     */
    public fun move(from: Slots, slot: Int, id: Int, amount: Int, to: Slots, stacking: Stacking): Int {
        if (amount <= 0) return 0
        val src = from[slot] ?: return 0
        if (src.id != id) return 0
        if (stacking.stacks(id)) return moveStack(from, slot, src, amount, to)
        var moved = 0
        val order = listOf(slot) + (0 until from.size).filter { it != slot }
        for (s in order) {
            if (moved >= amount) break
            val item = from[s] ?: continue
            if (item.id != id) continue
            val free = firstFree(to) ?: break
            to[free] = item
            from[s] = null
            moved++
        }
        return moved
    }

    private fun moveStack(from: Slots, slot: Int, src: Item, amount: Int, to: Slots): Int {
        val dest = (0 until to.size).firstOrNull { to[it]?.let { d -> d.id == src.id && d.vars == src.vars } == true }
        val room = if (dest != null) Int.MAX_VALUE - to[dest]!!.count else Int.MAX_VALUE
        val n = minOf(amount, src.count, room)
        if (n <= 0) return 0
        val target = dest ?: firstFree(to) ?: return 0
        val had = to[target]?.count ?: 0
        to[target] = Item(src.id, had + n, src.vars)
        from[slot] = if (src.count == n) null else src.copy(count = src.count - n)
        return n
    }

    /**
     * Swaps the two offers into each other's inventory, or changes nothing if either side can't take what's coming to
     * it.
     */
    public fun complete(firstInv: Slots, firstOffer: Slots, secondInv: Slots, secondOffer: Slots, stacking: Stacking): TradeResult {
        val toFirst = items(secondOffer)
        val toSecond = items(firstOffer)
        if (!fits(firstInv, toFirst, stacking)) return TradeResult.FirstFull
        if (!fits(secondInv, toSecond, stacking)) return TradeResult.SecondFull
        clear(firstOffer)
        clear(secondOffer)
        check(addAll(firstInv, toFirst, stacking).isEmpty())
        check(addAll(secondInv, toSecond, stacking).isEmpty())
        return TradeResult.Done
    }

    /** Puts an offer back into its owner's inventory; whatever doesn't fit comes back for the caller to drop. */
    public fun giveBack(offer: Slots, inv: Slots, stacking: Stacking): List<Item> {
        val back = items(offer)
        clear(offer)
        return addAll(inv, back, stacking)
    }

    public fun freeSlots(slots: Slots): Int = (0 until slots.size).count { slots[it] == null }

    private fun items(slots: Slots): List<Item> = (0 until slots.size).mapNotNull { slots[it] }

    private fun clear(slots: Slots) {
        for (i in 0 until slots.size) slots[i] = null
    }

    private fun fits(inv: Slots, items: List<Item>, stacking: Stacking): Boolean {
        val copy = ArraySlots(Array(inv.size) { inv[it] })
        return addAll(copy, items, stacking).isEmpty()
    }

    private fun addAll(inv: Slots, items: List<Item>, stacking: Stacking): List<Item> {
        val left = ArrayList<Item>()
        for (item in items) {
            if (stacking.stacks(item.id)) {
                val dest = (0 until inv.size).firstOrNull { inv[it]?.let { d -> d.id == item.id && d.vars == item.vars } == true }
                if (dest != null) {
                    val had = inv[dest]!!.count
                    if (Int.MAX_VALUE - had >= item.count) {
                        inv[dest] = item.copy(count = had + item.count)
                        continue
                    }
                    left += item
                    continue
                }
            }
            val free = firstFree(inv)
            if (free == null) left += item else inv[free] = item
        }
        return left
    }

    private fun firstFree(slots: Slots): Int? = (0 until slots.size).firstOrNull { slots[it] == null }
}

public class ArraySlots(private val items: Array<Item?>) : Slots {
    override val size: Int
        get() = items.size

    override fun get(slot: Int): Item? = items.getOrNull(slot)

    override fun set(slot: Int, item: Item?) {
        items[slot] = item
    }
}
