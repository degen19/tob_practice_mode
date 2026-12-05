package org.rsmod.content.raids.tob

import jakarta.inject.Inject
import java.util.WeakHashMap
import org.rsmod.api.config.refs.done.hitmark_groups
import org.rsmod.api.player.hit.processor.DamageOnlyPlayerHitProcessor
import org.rsmod.api.player.hit.takeInstantHit
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.script.onOpHeld1
import org.rsmod.game.entity.Player
import org.rsmod.game.hit.HitType
import org.rsmod.game.MapClock
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * The locator orb's Feel (the owner's recordings, 12/5): a hit of [FEEL_DAMAGE] that never takes your last Hitpoint (a
 * 0 at 1), once a tick however often it's clicked, landing as the click is read - before that tick's queued hits, so
 * Redemption can go off on it first. It does nothing while a hit is waiting to land on you, including on the tick it
 * lands - Verzik's green ball apart.
 */
class LocatorOrb @Inject constructor(private val hits: DamageOnlyPlayerHitProcessor, private val clock: MapClock) :
    PluginScript() {
    private val feltAt = WeakHashMap<Player, Int>()

    override fun ScriptContext.startup() {
        onOpHeld1(ORB) { feel(player) }
    }

    private fun feel(player: Player) {
        if (feltAt[player] == clock.cycle) return
        val hitsDue = HIT_QUEUES.sumOf { player.queueList.count(it) }
        val queued = hitsDue - minOf(hitsDue, GreenBallHits.queued(player, clock.cycle))
        if (queued > 0) return
        feltAt[player] = clock.cycle
        val damage = minOf(FEEL_DAMAGE, player.hitpoints - 1).coerceAtLeast(0)
        val hitmark = if (damage > 0) hitmark_groups.regular_damage else hitmark_groups.zero_damage
        player.takeInstantHit(HitType.Typeless, damage, hits, hitmark)
    }

    private companion object {
        const val ORB = "obj.ds2_orb"
        const val FEEL_DAMAGE = 10
        val HIT_QUEUES = listOf("queue.hit", "queue.impact_hit")
    }
}
