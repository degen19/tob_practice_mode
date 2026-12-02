package org.rsmod.content.raids.tob.solo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BloatProceduresTest {
    private fun ev(type: Int, tick: Int, x: Int, y: Int, rest: String) =
        "{\"type\":$type,\"stage\":11,\"tick\":$tick,\"xCoord\":$x,\"yCoord\":$y,$rest}"

    private fun player(name: String) = "\"player\":{\"name\":\"$name\"}"

    private val recording =
        listOf(
            ev(8, 0, 3288, 4440, "\"npc\":{\"id\":8359}"),
            ev(8, 1, 3289, 4440, "\"npc\":{\"id\":8359}"),
            ev(8, 2, 3290, 4440, "\"npc\":{\"id\":8359}"),
            ev(4, 1, 3303, 4447, player("me")),
            ev(4, 2, 3302, 4447, player("me")),
            ev(4, 3, 3300, 4446, player("me")),
            ev(4, 2, 3302, 4449, player("mate")),
            ev(5, 2, 0, 0, "${player("me")},\"attack\":{\"type\":\"SCYTHE\"}"),
            ev(11, 3, 0, 0, "${player("me")},\"spell\":{\"type\":\"HUMIDIFY\"}"),
            ev(11, 8, 0, 0, "${player("me")},\"spell\":{\"type\":\"HUMIDIFY\"}"),
            ev(5, 4, 0, 0, "${player("mate")},\"attack\":{\"type\":\"CLAW_SPEC\"}"),
            ev(110, 40, 0, 0, "\"bloatDown\":{}"),
            "{\"type\":4,\"stage\":12,\"tick\":5,\"xCoord\":1,\"yCoord\":1,${player("me")}}",
        ).joinToString("\n")

    @Test
    fun `a role is the player's part of the room, a tick back on the library's ticks`() {
        val room = BloatProcedures.role("me", recording)!!
        val tile = { n: com.fasterxml.jackson.databind.JsonNode -> n[0].asInt() to n[1].asInt() }
        assertEquals(mapOf("0" to (9 to 8), "1" to (10 to 8)), room.path("bloat").fields().asSequence().associate { it.key to tile(it.value) })
        assertEquals(listOf(39), room.path("downs").map { it.asInt() })
        val me = room.path("players").single()
        assertEquals("me", me.path("name").asText())
        assertEquals(mapOf("0" to (23 to 15), "1" to (22 to 15), "2" to (20 to 14)), me.path("track").fields().asSequence().associate { it.key to tile(it.value) })
        assertEquals(mapOf("1" to "SCYTHE"), me.path("acts").fields().asSequence().associate { it.key to it.value.asText() })
        assertEquals(listOf(2, 7), me.path("casts").map { it.asInt() })
        assertTrue(me.path("stall").asBoolean())
    }

    @Test
    fun `the team is everyone who stood in the room`() {
        assertEquals(2, BloatProcedures.teamSize(recording))
    }

    @Test
    fun `no role for someone who wasn't there`() {
        assertNull(BloatProcedures.role("someone", recording))
    }
}
