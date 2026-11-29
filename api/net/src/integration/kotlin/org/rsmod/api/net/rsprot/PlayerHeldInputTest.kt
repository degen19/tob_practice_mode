package org.rsmod.api.net.rsprot

import com.google.inject.AbstractModule
import com.google.inject.multibindings.Multibinder
import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import org.junit.jupiter.api.Test
import org.rsmod.api.player.hook.HeldEquipValidateHook
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.script.onOpNpc2
import org.rsmod.api.testing.GameTestState
import org.rsmod.game.MapClock
import org.rsmod.map.CoordGrid
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

class PlayerHeldInputTest {
    @Test
    fun GameTestState.`a click on the cycle a delay ends is taken that cycle`() =
        runInjectedGameTest(MapClock::class, Hooks, AttackTestScript::class) {
            val start = CoordGrid(0, 1, 1, 0, 0)
            allocZoneCollision(start)
            val npc = spawnNpc(start.translateX(1), checkNotNull(ServerCacheManager.getNpc(MAN.asRSCM(RSCMType.NPC))))
            player.teleport(start)
            player.delay = mapClock.cycle + 2

            player.opNpc2(npc)
            advance(ticks = 1)
            assertMessageNotSent(ATTACKED)

            player.opNpc2(npc)
            advance(ticks = 1)
            assertMessageNotSent(ATTACKED)

            player.opNpc2(npc)
            advance(ticks = 1)
            assertMessageSent(ATTACKED)
        }

    @Test
    fun GameTestState.`a click on the cycle a delayed script resumes does not cancel it`() =
        runInjectedGameTest(MapClock::class, Hooks) {
            val start = CoordGrid(0, 1, 1, 0, 0)
            val away = start.translateX(3)
            allocZoneCollision(start)
            player.teleport(start)
            advance(ticks = 1)
            player.withProtectedAccess {
                delay(1)
                mes(RESUMED)
            }

            player.moveGameClick(away)
            advance(ticks = 1)
            assertMessageSent(RESUMED)
            advance(ticks = 3)
            assertEquals(away, player.coords)
        }

    private object Hooks : AbstractModule() {
        override fun configure() {
            Multibinder.newSetBinder(binder(), HeldEquipValidateHook::class.java)
        }
    }

    private class AttackTestScript : PluginScript() {
        override fun ScriptContext.startup() {
            onOpNpc2(MAN) { attacked() }
        }

        private fun ProtectedAccess.attacked() {
            mes(ATTACKED)
        }
    }

    private companion object {
        const val ATTACKED = "Attacked."
        const val RESUMED = "Script resumed."
        const val MAN = "npc.man"
    }
}
