package org.rsmod.content.other.servernotices

import com.github.michaelbull.logging.InlineLogger
import jakarta.inject.Inject
import java.io.File
import org.rsmod.api.game.process.GameLifecycle
import org.rsmod.api.player.output.ChatType
import org.rsmod.api.player.output.mes
import org.rsmod.api.script.onEvent
import org.rsmod.game.GameUpdate
import org.rsmod.game.MapClock
import org.rsmod.game.entity.PlayerList
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * Lets the host announce things in game by dropping files into `$TOB_CONTROL_DIR` (deploy/uk/release.sh):
 * `notice` broadcasts its text; `reboot` starts the client reboot timer for the number of seconds on its first
 * line and broadcasts the rest, repeating it at the [REMINDERS] marks.
 */
class ServerNoticesScript
@Inject
constructor(
    private val mapClock: MapClock,
    private val players: PlayerList,
    private val update: GameUpdate,
) : PluginScript() {
    private val logger = InlineLogger()
    private val dir = System.getenv("TOB_CONTROL_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
    private var rebootAt = -1
    private var rebootMessage = ""

    override fun ScriptContext.startup() {
        val dir = dir ?: return
        dir.mkdirs()
        File(dir, REBOOT).delete()
        File(dir, NOTICE).delete()
        onEvent<GameLifecycle.StartCycle> { tick(dir) }
    }

    private fun tick(dir: File) {
        if (rebootAt >= 0) remind()
        if (mapClock.cycle % CHECK_TICKS != 0) return
        take(File(dir, NOTICE))?.let { broadcast(it.trim()) }
        take(File(dir, REBOOT))?.let(::startReboot)
    }

    private fun take(file: File): String? {
        if (!file.isFile) return null
        val text = runCatching { file.readText() }.getOrNull()
        file.delete()
        return text
    }

    private fun startReboot(text: String) {
        val seconds = text.lineSequence().first().trim().toIntOrNull()
        if (seconds == null || seconds <= 0 || update.state is GameUpdate.State.Updating) {
            logger.warn { "Ignored reboot request: $text" }
            return
        }
        val ticks = (seconds * 1000 / TICK_MS).coerceAtMost(MAX_TICKS)
        rebootMessage = text.lineSequence().drop(1).joinToString(" ").trim()
        rebootAt = mapClock.cycle + ticks
        update.startCountdown(ticks)
        logger.info { "Reboot in $seconds seconds: $rebootMessage" }
        broadcast(rebootText(seconds / 60))
    }

    private fun remind() {
        val left = rebootAt - mapClock.cycle
        if (left <= 0) {
            rebootAt = -1
            return
        }
        val minutes = REMINDERS.firstOrNull { it * 60_000 / TICK_MS == left } ?: return
        broadcast(rebootText(minutes))
    }

    private fun rebootText(minutes: Int): String {
        val time = if (minutes == 1) "1 minute" else "$minutes minutes"
        val why = if (rebootMessage.isEmpty()) "" else " $rebootMessage."
        return "The server will restart for an update in $time.$why Log back in (and reopen the launcher " +
            "or refresh the browser) once it's back. - Server Agent"
    }

    private fun broadcast(text: String) {
        if (text.isEmpty()) return
        for (player in players) player.mes(text, ChatType.Broadcast)
    }

    private companion object {
        const val NOTICE = "notice"
        const val REBOOT = "reboot"
        const val CHECK_TICKS = 5
        const val TICK_MS = 600
        const val MAX_TICKS = 65535
        val REMINDERS = listOf(10, 5, 1)
    }
}
