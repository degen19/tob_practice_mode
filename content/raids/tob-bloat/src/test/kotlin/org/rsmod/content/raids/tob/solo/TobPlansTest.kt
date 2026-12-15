package org.rsmod.content.raids.tob.solo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TobPlansTest {
    @Test
    fun `a plan with settings, aimed lines and team settings round-trips`() {
        val plan =
            RoomPlan(
                PlanRoom.Maiden,
                listOf(
                    SeatPlan(mapOf("spec" to 1, "lb" to 2), mapOf("open" to listOf(PlanMove('t'), PlanMove('x')), "p70" to listOf(PlanMove('h', 6, "7n4a"), PlanMove('s', 0, "7n1"), PlanMove('m')))),
                    SeatPlan(),
                    SeatPlan(lines = mapOf("p30" to listOf(PlanMove('t', 10)))),
                ),
                mapOf("chally" to 1),
            )
        assertEquals(plan, RoomPlan.decode(PlanRoom.Maiden, plan.encode()))
    }

    @Test
    fun `the builder's codes read as moves`() {
        assertEquals(listOf(PlanMove('h', 6, "7n4a"), PlanMove('t', 10), PlanMove('m')), PlanMove.parseLine("h6(7n4a)t10m"))
    }

    @Test
    fun `untouched settings play as the server's procedure`() {
        val empty = RoomPlan(PlanRoom.Xarpus, emptyList())
        val open = PlanSchema.rows(PlanRoom.Xarpus).filterIsInstance<PlanSchema.Setting>().first { it.key == "open" }
        assertEquals("Maul", open.show(PlanSchema.value(empty, open, 3, 0)))
        assertEquals("Bgs", open.show(PlanSchema.value(empty, open, 3, 2)))
    }
}
