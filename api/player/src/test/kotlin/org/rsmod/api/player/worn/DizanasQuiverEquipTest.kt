@file:OptIn(UncheckedType::class)

package org.rsmod.api.player.worn

import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.types.util.UncheckedType
import dev.openrune.util.Wearpos
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import org.junit.jupiter.api.parallel.ResourceLock
import org.rsmod.api.testing.capture.CaptureClient
import org.rsmod.game.entity.Player
import org.rsmod.game.inv.InvObj
import org.rsmod.game.inv.Inventory

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("ServerCacheManager")
class DizanasQuiverEquipTest {
    private fun player(): Player =
        Player(client = CaptureClient()).apply {
            inv = Inventory(checkNotNull(ServerCacheManager.getInventory("inv.inv".asRSCM(RSCMType.INV))), arrayOfNulls(28))
            worn = Inventory(checkNotNull(ServerCacheManager.getInventory("inv.worn".asRSCM(RSCMType.INV))), arrayOfNulls(14))
            DizanasQuiver.store(this, -1, 0)
        }

    private fun obj(name: String): Int = name.asRSCM(RSCMType.OBJ)

    private fun count(p: Player, id: Int): Long =
        p.inv.objs.filterNotNull().filter { it.id == id }.sumOf { it.count.toLong() } +
            (p.worn[Wearpos.Quiver.slot]?.takeIf { it.id == id }?.count?.toLong() ?: 0) +
            (if (DizanasQuiver.storedObj(p) == id) DizanasQuiver.storedCount(p).toLong() else 0)

    @Test
    fun `other ammo goes into an empty quiver when the quiver is worn`() {
        val p = player()
        p.worn[Wearpos.Back.slot] = InvObj(QUIVER)
        p.worn[Wearpos.Quiver.slot] = InvObj(RUNE, 50)
        p.inv[4] = InvObj(DRAGON, 30)
        assertTrue(DizanasQuiver.equipInto(p, p.inv, 4))
        assertEquals(InvObj(RUNE, 50), p.worn[Wearpos.Quiver.slot])
        assertEquals(obj(DRAGON), DizanasQuiver.storedObj(p))
        assertEquals(30, DizanasQuiver.storedCount(p))
        assertNull(p.inv[4])
    }

    @Test
    fun `a carried quiver tops up the same ammo and keeps what would overflow`() {
        val p = player()
        p.inv[0] = InvObj(QUIVER)
        p.worn[Wearpos.Quiver.slot] = InvObj(RUNE, 50)
        DizanasQuiver.store(p, obj(DRAGON), Int.MAX_VALUE - 10)
        p.inv[4] = InvObj(DRAGON, 30)
        val before = count(p, obj(DRAGON))
        assertTrue(DizanasQuiver.equipInto(p, p.inv, 4))
        assertEquals(Int.MAX_VALUE, DizanasQuiver.storedCount(p))
        assertEquals(InvObj(DRAGON, 20), p.inv[4])
        assertEquals(before, count(p, obj(DRAGON)))
    }

    @Test
    fun `a full quiver with other ammo leaves the equip to the ammo slot`() {
        val p = player()
        p.worn[Wearpos.Back.slot] = InvObj(QUIVER)
        p.worn[Wearpos.Quiver.slot] = InvObj(RUNE, 50)
        DizanasQuiver.store(p, obj(ADAMANT), 40)
        p.inv[4] = InvObj(DRAGON, 30)
        assertFalse(DizanasQuiver.equipInto(p, p.inv, 4))
        assertEquals(InvObj(DRAGON, 30), p.inv[4])
        assertEquals(40, DizanasQuiver.storedCount(p))
    }

    @Test
    fun `no quiver, no worn ammo, or the same ammo worn - a normal equip`() {
        val none = player()
        none.worn[Wearpos.Quiver.slot] = InvObj(RUNE, 50)
        none.inv[4] = InvObj(DRAGON, 30)
        assertFalse(DizanasQuiver.equipInto(none, none.inv, 4))

        val empty = player()
        empty.worn[Wearpos.Back.slot] = InvObj(QUIVER)
        empty.inv[4] = InvObj(DRAGON, 30)
        assertFalse(DizanasQuiver.equipInto(empty, empty.inv, 4))

        val same = player()
        same.worn[Wearpos.Back.slot] = InvObj(QUIVER)
        same.worn[Wearpos.Quiver.slot] = InvObj(DRAGON, 50)
        same.inv[4] = InvObj(DRAGON, 30)
        assertFalse(DizanasQuiver.equipInto(same, same.inv, 4))
        assertEquals(InvObj(DRAGON, 30), same.inv[4])
    }

    private companion object {
        const val QUIVER = "obj.dizanas_quiver_infinite"
        const val RUNE = "obj.rune_arrow"
        const val DRAGON = "obj.dragon_arrow"
        const val ADAMANT = "obj.adamant_arrow"

        @JvmStatic
        @BeforeAll
        fun cache() {
            ServerCacheManager.init(240)
        }
    }
}
