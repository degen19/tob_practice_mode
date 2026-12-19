package org.rsmod.api.net.rsprot

import org.junit.jupiter.api.Test
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.script.onOpLoc1
import org.rsmod.api.testing.GameTestState
import org.rsmod.api.testing.scope.GameTestScope
import org.rsmod.game.MapClock
import org.rsmod.map.CoordGrid
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/** A stall as a Lunar cast sets it (see `LunarStall.stall`): delayed, the path held from the cast tick or not. */
class PlayerStallMovementTest {
    @Test
    fun GameTestState.`a walk already under way stands still for the stall and goes on as it ends`() =
        runInjectedGameTest(MapClock::class) {
            val start = setUp()
            player.moveGameClick(start.translateX(FAR))
            advance(ticks = 2)

            val steps = stalledSteps()

            assertEquals(listOf(0, 0, 0, 2, 2), steps)
            advanceUntil({ player.coords == start.translateX(FAR) })
        }

    @Test
    fun GameTestState.`a walk click during the stall is dropped and the walk goes on as it ends`() =
        runInjectedGameTest(MapClock::class) {
            val start = setUp()
            player.moveGameClick(start.translateX(FAR))
            advance(ticks = 2)
            val other = player.coords.translateZ(FAR)

            val steps = stalledSteps(clickOnSecondTick = { player.moveGameClick(other) })

            assertEquals(listOf(0, 0, 0, 2, 2), steps)
            advanceUntil({ player.coords == start.translateX(FAR) })
        }

    @Test
    fun GameTestState.`a red click on something standing still carries on through the stall`() =
        runInjectedGameTest(MapClock::class, null, CrateScript::class) {
            val start = setUp()
            val crate = placeMapLoc(start.translateX(FAR), CRATE)
            player.opLoc1(crate)
            advance(ticks = 2)

            val steps = stalledSteps()

            assertEquals(listOf(2, 2, 2, 2, 2), steps)
        }

    @Test
    fun GameTestState.`a red click made as the stall is cast from standing is held`() =
        runInjectedGameTest(MapClock::class, null, CrateScript::class) {
            val start = setUp()
            val crate = placeMapLoc(start.translateX(FAR), CRATE)
            player.opLoc1(crate)

            val steps = stalledSteps(castOnTheMove = false)

            assertEquals(listOf(0, 0, 0), steps.take(STALL))
        }

    @Test
    fun GameTestState.`a stall that doesn't hold the path walks on through it`() =
        runInjectedGameTest(MapClock::class) {
            val start = setUp()
            player.moveGameClick(start.translateX(FAR))
            advance(ticks = 2)

            val steps = stalledSteps(holdsPath = false)

            assertEquals(listOf(2, 2, 2, 2, 2), steps)
        }

    private fun GameTestScope.setUp(): CoordGrid {
        val start = CoordGrid(0, 1, 1, 8, 8)
        for (zx in 0..3) for (zz in 0..3) allocZoneCollision(start.translate(zx * 8, zz * 8))
        player.teleport(start)
        player.enableRun()
        advance(ticks = 1)
        return start
    }

    private fun GameTestScope.stalledSteps(
        holdsPath: Boolean = true,
        castOnTheMove: Boolean = true,
        clickOnSecondTick: () -> Unit = {},
    ): List<Int> {
        val end = mapClock.cycle + STALL
        player.stallCastOnTheMove = castOnTheMove
        if (holdsPath) player.pathHeldUntil = end
        player.delay = end
        return (0 until STALL + 2).map { tick ->
            if (tick == 1) clickOnSecondTick()
            val before = player.coords
            advance(ticks = 1)
            before.chebyshevDistance(player.coords)
        }
    }

    private class CrateScript : PluginScript() {
        override fun ScriptContext.startup() {
            onOpLoc1(CRATE) { searched() }
        }

        private fun ProtectedAccess.searched() {
            mes("Searched.")
        }
    }

    private companion object {
        const val STALL = 3
        const val FAR = 20
        const val CRATE = "loc.crate"
    }
}
