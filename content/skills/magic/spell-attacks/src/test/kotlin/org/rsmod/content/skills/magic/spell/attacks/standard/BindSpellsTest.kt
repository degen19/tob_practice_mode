package org.rsmod.content.skills.magic.spell.attacks.standard

import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.rsmod.api.player.hands
import org.rsmod.api.player.hat
import org.rsmod.api.player.legs
import org.rsmod.api.player.torso
import org.rsmod.content.skills.magic.spell.attacks.ancient.TestCache
import org.rsmod.content.skills.magic.spell.attacks.ancient.player
import org.rsmod.content.skills.magic.spell.attacks.standard.BindSpells.BindSpell
import org.rsmod.game.inv.InvObj

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BindSpellsTest {
    @BeforeAll
    fun cache() {
        TestCache.load()
    }

    @Test
    fun `holds and max hits match the wiki`() {
        assertEquals(listOf(8, 16, 24), BindSpell.entries.map { it.holdTicks })
        assertEquals(listOf(0, 2, 5), BindSpell.entries.map { it.maxHit })
        for (spell in BindSpell.entries) assertNotNull(ServerCacheManager.getItem(spell.obj.asRSCM()))
    }

    @Test
    fun `no swampbark adds nothing`() {
        assertEquals(0, BindSpells.swampbarkTicks(player()))
    }

    @Test
    fun `helm body and legs add 2 ticks each, up to 6`() {
        val p = player()
        p.hat = InvObj("obj.swampbark_helm")
        assertEquals(2, BindSpells.swampbarkTicks(p))
        p.torso = InvObj("obj.swampbark_body")
        assertEquals(4, BindSpells.swampbarkTicks(p))
        p.legs = InvObj("obj.swampbark_legs")
        assertEquals(6, BindSpells.swampbarkTicks(p))
        assertEquals(listOf(14, 22, 30), BindSpell.entries.map { it.holdTicks + BindSpells.swampbarkTicks(p) })
    }

    @Test
    fun `gauntlets add nothing`() {
        val p = player()
        p.hands = InvObj("obj.swampbark_gauntlets")
        assertEquals(0, BindSpells.swampbarkTicks(p))
    }
}
