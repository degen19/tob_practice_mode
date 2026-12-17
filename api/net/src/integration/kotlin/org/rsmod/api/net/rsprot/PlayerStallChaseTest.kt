package org.rsmod.api.net.rsprot

import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import org.junit.jupiter.api.Test
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.script.onApNpc2
import org.rsmod.api.script.onOpNpc2
import org.rsmod.api.testing.GameTestState
import org.rsmod.game.MapClock
import org.rsmod.game.entity.Npc
import org.rsmod.map.CoordGrid
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

class PlayerStallChaseTest {
    @Test
    fun GameTestState.`a chase held by a stall paths to where the target is when it ends`() =
        runInjectedGameTest(MapClock::class, null, ChaseScript::class) {
            val base = CoordGrid(0, 1, 1, 0, 0)
            for (zx in 0..3) for (zz in 0..3) allocZoneCollision(base.translate(zx * 8, zz * 8))
            val start = base.translate(8, 8)
            val target = checkNotNull(ServerCacheManager.getNpc(TARGET.asRSCM(RSCMType.NPC)))
            val npc = spawnNpc(start.translateX(1), target)
            player.teleport(start.translateX(-1))
            for (dx in 1..3) for (dz in 1..3) placeMapLoc(start.translate(dx, dz), PILLAR)
            player.enableRun()
            advance(ticks = 1)
            player.opNpc2(npc)
            advance(ticks = 3)

            val stall = mapClock.cycle + HELD
            player.delay = stall
            player.pathHeldUntil = stall
            val path = (2..4).map { start.translate(it, 0) } + (1..6).map { start.translate(4, it) }
            var step = 0
            while (mapClock.cycle < stall) {
                npc.coords = path[step++]
                npc.lastMovement = mapClock.cycle
                advance(ticks = 1)
            }
            npc.coords = path[step]
            npc.lastMovement = mapClock.cycle
            val before = player.coords
            advance(ticks = 1)

            assertEquals(2, before.chebyshevDistance(player.coords))
            val end = checkNotNull(player.routeDestination.lastOrNull())
            assertEquals(1, end.chebyshevDistance(npc.coords))
            assertTrue(end.x == npc.coords.x || end.z == npc.coords.z)
        }

    private class ChaseScript : PluginScript() {
        override fun ScriptContext.startup() {
            onApNpc2(TARGET) { apRange(-1) }
            onOpNpc2(TARGET) { keepChasing(it.npc) }
        }

        private fun ProtectedAccess.keepChasing(npc: Npc) {
            opNpc2(npc)
        }
    }

    private companion object {
        const val TARGET = "npc.cow"
        const val PILLAR = "loc.crate"
        const val HELD = 7
    }
}
