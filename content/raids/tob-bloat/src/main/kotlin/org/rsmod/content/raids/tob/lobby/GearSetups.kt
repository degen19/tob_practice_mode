package org.rsmod.content.raids.tob.lobby

import dev.openrune.ServerCacheManager
import dev.openrune.util.Wearpos
import org.rsmod.api.combat.commons.magic.Spellbook
import org.rsmod.api.player.events.interact.HeldEquipEvents
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.events.EventBus
import org.rsmod.game.entity.Player
import org.rsmod.game.inv.InvObj
import org.rsmod.game.inv.Inventory

/** Saved gear: what's worn (by wearpos slot), the inventory, and the spellbook. */
data class GearSetup(val worn: List<InvObj?>, val pack: List<InvObj?>, val book: Spellbook) {
    init {
        require(worn.size == WORN && pack.size == PACK) { "a setup is $WORN worn and $PACK pack slots" }
    }

    val weapon: InvObj?
        get() = worn[Wearpos.RightHand.slot]

    /** How a setup is told apart in menus (setups can't be named): its weapon, or what it wears. */
    fun label(): String {
        val main = weapon ?: worn.firstOrNull { it != null } ?: pack.firstOrNull { it != null } ?: return "empty"
        return ServerCacheManager.getItem(main.id)?.name ?: "item ${main.id}"
    }

    /** Writes this setup into [inv] at [at]: [WORN] worn slots, then [PACK] pack slots. */
    fun write(inv: Inventory, at: Int) {
        for (i in 0 until WORN) inv[at + i] = worn[i]
        for (i in 0 until PACK) inv[at + WORN + i] = pack[i]
    }

    /** Puts this setup on [player], replacing what they wear and carry (the practice server's supplies are free). */
    fun applyTo(player: Player, eventBus: EventBus) {
        for (i in 0 until WORN) player.worn[i] = worn[i]
        for (i in 0 until PACK) player.inv[i] = pack[i]
        for (pos in listOf(Wearpos.RightHand, Wearpos.LeftHand)) {
            val obj = player.worn[pos.slot] ?: continue
            val type = ServerCacheManager.getItem(obj.id) ?: continue
            eventBus.publish(HeldEquipEvents.WearposChange(player, pos, type))
        }
        player.rebuildAppearance()
    }

    companion object {
        const val WORN = 14
        const val PACK = 28
        const val SIZE = WORN + PACK

        fun capture(player: Player, book: Spellbook): GearSetup =
            GearSetup((0 until WORN).map { player.worn[it] }, (0 until PACK).map { player.inv[it] }, book)

        fun read(inv: Inventory, at: Int, book: Spellbook): GearSetup =
            GearSetup((0 until WORN).map { inv[at + it] }, (0 until PACK).map { inv[at + WORN + it] }, book)
    }
}

/**
 * A player's own saved setups: [SLOTS] of them, each a Perm inventory ([GearSetup.SIZE]) saved with the character,
 * with one Perm varp holding each slot's state in [BITS] bits (0: empty, else 1 + its spellbook).
 */
object PersonalSetups {
    const val SLOTS = 5
    private const val BITS = 3
    private const val VARP = "varp.tob_setups"
    private val INVS = listOf("inv.tob_setup_1", "inv.tob_setup_2", "inv.tob_setup_3", "inv.tob_setup_4", "inv.tob_setup_5")

    fun get(player: Player, slot: Int): GearSetup? {
        val state = state(player, slot)
        if (state == 0) return null
        return GearSetup.read(player.invMap.getOrPut(INVS[slot]), 0, Spellbook.entries[state - 1])
    }

    fun save(player: Player, slot: Int, setup: GearSetup) {
        setup.write(player.invMap.getOrPut(INVS[slot]), 0)
        setState(player, slot, 1 + setup.book.ordinal)
    }

    fun delete(player: Player, slot: Int) {
        val inv = player.invMap.getOrPut(INVS[slot])
        for (i in 0 until GearSetup.SIZE) inv[i] = null
        setState(player, slot, 0)
    }

    private fun state(player: Player, slot: Int): Int = SetupBits.get(player.vars[VARP], slot * BITS, BITS)

    private fun setState(player: Player, slot: Int, value: Int) {
        VarPlayerIntMapSetter.set(player, VARP, SetupBits.set(player.vars[VARP], slot * BITS, BITS, value))
    }
}

/** Bit fields packed into a varp's 32 bits. */
object SetupBits {
    fun get(packed: Int, from: Int, bits: Int): Int = (packed ushr from) and ((1 shl bits) - 1)

    fun set(packed: Int, from: Int, bits: Int, value: Int): Int {
        val mask = ((1 shl bits) - 1) shl from
        return (packed and mask.inv()) or ((value shl from) and mask)
    }
}
