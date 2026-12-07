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
        val lists = plan("Ea0.TMS...").lists(NyloRole.Melee, melee)
        assertEquals(listOf("tbr", "maul", "scythe"), lists[0])
        val ax = plan("Ea0.XRS...").lists(NyloRole.Melee, melee)
        assertEquals(listOf("ax", "ralos", "scythe"), ax[0])
    }

    @Test
    fun `specs replace the built-in specs and keep the backend lines in place`() {
        val lists = plan("Ea0.TMS..Z.D").lists(NyloRole.Melee, melee)
        assertEquals(listOf("qscy"), lists[1])
        assertEquals(listOf("qs1", "qs1", "zcbs", "qscy"), lists[2])
        assertEquals(listOf("tdin", "tdin2", "qscy"), lists[3])
    }

    @Test
    fun `no specs in a phase drops the built-in ones`() {
        val lists = plan("Ea0....").lists(NyloRole.Melee, melee)
        assertEquals(melee[0], lists[0], "an empty opening keeps the built-in one")
        assertEquals(listOf("qs1", "qs1", "qscy"), lists[2])
        assertEquals(listOf("qscy"), lists[3])
    }

    @Test
    fun `roles without a seat keep their built-in lists`() {
        assertEquals(melee, plan("Ra0.tS...").lists(NyloRole.Melee, melee))
    }

    @Test
    fun `starting spec and LB cycles are read`() {
        val seat = plan("Fb2.TXRT...,Ea3.TMS...").seats.getValue(NyloRole.Freezer)
        assertEquals(95, seat.startSpec)
        assertEquals(2, seat.lbCycles)
    }

    @Test
    fun `bad codes say why`() {
        assertTrue(MaidenProcedure.parse("Qa0....").isFailure)
        assertTrue(MaidenProcedure.parse("Fa0.TQ...").isFailure)
        assertTrue(MaidenProcedure.parse("Fa0.T").isFailure)
        assertTrue(MaidenProcedure.parse("Fa0....,Fa0....").isFailure)
        assertTrue(MaidenProcedure.parse("Fc0....").isFailure)
    }
}
