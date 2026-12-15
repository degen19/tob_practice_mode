@file:OptIn(dev.openrune.types.util.UncheckedType::class)

package org.rsmod.content.raids.tob.lobby

import org.rsmod.game.inv.InvObj

/**
 * A planned trade or drop carried out on two players' slots: [take] lifts up to the planned count of an item off the
 * giver (pack first, then what it wears), [put] stacks or slots it into the taker's pack. What doesn't fit is handed
 * back as the overflow, for the caller to drop at the taker's feet, so nothing is made or lost.
 */
object TeamMoves {
    /** Up to [count] of [obj] off [pack] and then [worn]; null when the giver has none. */
    fun take(pack: Array<InvObj?>, worn: Array<InvObj?>, obj: Int, count: Int): InvObj? {
        var left = count
        var vars = 0
        for (slots in listOf(pack, worn)) {
            for (i in slots.indices) {
                if (left == 0) break
                val held = slots[i] ?: continue
                if (held.id != obj) continue
                val n = minOf(left, held.count)
                vars = held.vars
                slots[i] = if (n == held.count) null else InvObj(obj, held.count - n, held.vars)
                left -= n
            }
        }
        val taken = count - left
        return if (taken == 0) null else InvObj(obj, taken, vars)
    }

    /** [item] into [pack]: onto its stack ([stackable]) without passing Int.MAX_VALUE, else one a free slot. The rest comes back. */
    fun put(pack: Array<InvObj?>, item: InvObj, stackable: Boolean): InvObj? {
        if (stackable) {
            val at = pack.indexOfFirst { it?.id == item.id }
            if (at >= 0) {
                val held = pack[at]!!
                val room = Int.MAX_VALUE - held.count
                if (room >= item.count) {
                    pack[at] = InvObj(item.id, held.count + item.count, held.vars)
                    return null
                }
                pack[at] = InvObj(item.id, Int.MAX_VALUE, held.vars)
                return InvObj(item.id, item.count - room, item.vars)
            }
            val free = pack.indexOfFirst { it == null }
            if (free < 0) return item
            pack[free] = item
            return null
        }
        var left = item.count
        for (i in pack.indices) {
            if (left == 0) break
            if (pack[i] != null) continue
            pack[i] = InvObj(item.id, 1, item.vars)
            left--
        }
        return if (left == 0) null else InvObj(item.id, left, item.vars)
    }
}
