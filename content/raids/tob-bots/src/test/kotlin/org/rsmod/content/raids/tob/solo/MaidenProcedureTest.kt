package org.rsmod.content.raids.tob.solo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MaidenProcedureTest {
    private val melee =
        listOf(
            listOf("tbr", "maul", "scythe"),
            listOf("qscy"),
            listOf("qs1", "qs1", "tdin", "surge", "tdin2", "qscy"),
            listOf("claws", "qscy"),
        )

    private fun plan(code: String) = MaidenProcedure.parse(code).getOrThrow()

    @Test
    fun `the opening is used line for line`() {
        val lists = plan("ea0.tms...").lists(NyloRole.Melee, melee)
        assertEquals(listOf("tbr", "maul", "scythe"), lists[0])
        val ax = plan("ea0.xrs...").lists(NyloRole.Melee, melee)
        assertEquals(listOf("ax", "ralos", "scythe"), ax[0])
    }

    @Test
    fun `specs replace the built-in specs and keep the backend lines in place`() {
        val lists = plan("ea0.tms..z.d").lists(NyloRole.Melee, melee)
        assertEquals(listOf("qscy"), lists[1])
        assertEquals(listOf("qs1", "qs1", "zcbs", "qscy"), lists[2])
        assertEquals(listOf("tdin", "tdin2", "qscy"), lists[3])
    }

    @Test
    fun `no specs in a phase drops the built-in ones`() {
        val lists = plan("ea0....").lists(NyloRole.Melee, melee)
        assertEquals(melee[0], lists[0], "an empty opening keeps the built-in one")
        assertEquals(listOf("qs1", "qs1", "qscy"), lists[2])
        assertEquals(listOf("qscy"), lists[3])
    }

    @Test
    fun `roles without a seat keep their built-in lists`() {
        assertEquals(melee, plan("ra0.as...").lists(NyloRole.Melee, melee))
    }

    @Test
    fun `starting spec and LB cycles are read`() {
        val seat = plan("fb2.txrt...,ea3.tms...").seats.getValue(NyloRole.Freezer)
        assertEquals(95, seat.startSpec)
        assertEquals(2, seat.lbCycles)
    }

    @Test
    fun `the team builder's server defaults play the built-in lists exactly`() {
        val ranger4 = listOf(listOf("tba", "scythe"), listOf("qscy"), listOf("qn12", "qn12", "qchin", "surge", "zcbs", "qscy"), listOf("qspec", "qscy"))
        val code4 = plan("fa0.txrt..uz.,ma0.txrat..uz.,ra0.as..uz.,ea0.tms..du.c")
        assertEquals(melee, code4.lists(NyloRole.Melee, melee))
        assertEquals(ranger4, code4.lists(NyloRole.Ranger, ranger4))
        val melee3 = listOf(listOf("tbr", "ralos", "scythe"), listOf("tdps"), listOf("tdin", "surge", "tdin2", "tdps"), listOf("tdps", "zcbs", "tdps"))
        val mage3 = listOf(listOf("tbr", "ralos", "ax", "tbr"), listOf("tfz", "tfz", "tfz", "tfz", "tfz", "surge", "zcbs", "tbr"), listOf("tfz", "tfz", "tfz", "tfz", "tfz", "tpile"), listOf("tfz", "tfz", "tfz", "tfz", "tfz", "tpile", "scythe"))
        val code3 = plan("ma0.trxt.uz..,ra0.trs..uz.,ea0.trs..du.z")
        assertEquals(melee3, code3.lists(NyloRole.Melee, melee3))
        assertEquals(mage3, code3.lists(NyloRole.Mage, mage3))
    }

    @Test
    fun `codes typed in capitals read the same`() {
        assertEquals(plan("ea0.tms..z.d").lists(NyloRole.Melee, melee), plan("EA0.TMS..Z.D").lists(NyloRole.Melee, melee))
    }

    @Test
    fun `bad codes say why`() {
        assertTrue(MaidenProcedure.parse("qa0....").isFailure)
        assertTrue(MaidenProcedure.parse("fa0.tq...").isFailure)
        assertTrue(MaidenProcedure.parse("fa0.t").isFailure)
        assertTrue(MaidenProcedure.parse("fa0....,fa0....").isFailure)
        assertTrue(MaidenProcedure.parse("fc0....").isFailure)
    }
}
