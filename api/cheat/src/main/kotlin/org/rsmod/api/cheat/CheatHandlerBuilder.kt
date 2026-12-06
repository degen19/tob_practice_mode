package org.rsmod.api.cheat

import com.github.michaelbull.logging.InlineLogger
import dev.or2.central.account.Rights
import org.rsmod.api.player.output.mes
import org.rsmod.game.cheat.Cheat
import org.rsmod.game.cheat.CheatHandler
import org.rsmod.game.entity.Player

private val logger = InlineLogger()

@DslMarker private annotation class CheatBuilderDsl

@CheatBuilderDsl
public class CheatHandlerBuilder(public val command: String) {
    public var desc: String? = null
    /** Administrators only unless a command is meant for every player (set it to null). */
    public var requiredRights: Rights? = Rights.ADMINISTRATOR
    public var invalidArgs: String? = null
    public var invalidRights: String? = null
    public var exception: String? = DEFAULT_EXCEPTION
    /** Who `::commands` lists it for; by default whoever [requiredRights] lets run it. */
    public var visibleTo: ((Player) -> Boolean)? = null

    private var cheat: (Cheat.() -> Unit)? = null

    public fun build(): CheatHandler {
        val cheat = cheat ?: error("`cheat` must be set.")
        val desc = desc ?: error("`desc` must be set.")
        val argsErr = invalidArgs ?: DEFAULT_ARG_ERR
        val action = wrapCheat(argsErr, invalidRights, exception, requiredRights, cheat)
        val rights = requiredRights
        val visible = visibleTo ?: { player: Player -> rights == null || player.modLevel.isAtLeast(rights) }
        return CheatHandler(desc, action, cheat.javaClass.classLoader, visible)
    }

    public fun cheat(cheat: Cheat.() -> Unit) {
        this.cheat = cheat
    }

    private fun wrapCheat(
        invalidArgsMsg: String,
        invalidRightsMsg: String?,
        exceptionMsg: String?,
        requiredRights: Rights?,
        cheat: Cheat.() -> Unit,
    ): Cheat.() -> Unit = action@{
        if (requiredRights != null && !player.modLevel.isAtLeast(requiredRights)) {
            invalidRightsMsg?.let(player::mes)
            return@action
        }
        try {
            cheat()
        } catch (_: NumberFormatException) {
            player.mes(invalidArgsMsg)
        } catch (_: IndexOutOfBoundsException) {
            player.mes(invalidArgsMsg)
        } catch (e: Exception) {
            exceptionMsg?.let(player::mes)
            logger.error(e) { "Error executing command `$command` for player: $player." }
        }
    }

    public companion object {
        public const val DEFAULT_ARG_ERR: String = "Invalid arguments!"
        public const val DEFAULT_EXCEPTION: String =
            "Uncaught exception! Please report this to an Administrator."
    }
}
