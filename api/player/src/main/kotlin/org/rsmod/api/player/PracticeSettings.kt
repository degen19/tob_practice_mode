package org.rsmod.api.player

import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.game.entity.Player

/**
 * Practice switches (the rotten potato's right-click), each player's own:
 * - [noDeaths]: the player still takes every hit but never drops below 1 hitpoint.
 * - [infiniteHp]: the player's hits on NPCs still roll and show their hitsplats, but take nothing off.
 * - [infiniteSuppliesFor], [infinitePrayer], [alwaysMaxHitFor], [infiniteSpecFor]: for the player themself; raid bots
 *   (negative account ids) never get them, so they keep playing as real teams do.
 * - [maxVerzikCrabs]: a whole room's, so a room reads its leader's.
 *
 * Nylo wave labels and death indicators are client plugins now (Nyloer, Nylo Death Indicators), not switches here.
 */
public object PracticeSettings {
    /** Test runs (`TOB_NODEATH` and the bot harnesses): everyone as if they had deaths off. */
    @Volatile public var forceNoDeaths: Boolean = false

    public fun noDeaths(player: Player): Boolean = forceNoDeaths || player.flag("varbit.tob_practice_no_deaths")

    public fun infiniteHp(player: Player): Boolean = player.flag("varbit.tob_practice_infinite_hp")

    public fun infiniteSuppliesFor(player: Player): Boolean = !player.isRaidBot && player.flag("varbit.tob_practice_infinite_supplies")

    public fun infinitePrayer(player: Player): Boolean = !player.isRaidBot && player.flag("varbit.tob_practice_infinite_prayer")

    public fun alwaysMaxHitFor(player: Player): Boolean = !player.isRaidBot && player.flag("varbit.tob_practice_always_max_hit")

    public fun infiniteSpecFor(player: Player): Boolean = !player.isRaidBot && player.flag("varbit.tob_practice_infinite_spec")

    public fun maxVerzikCrabs(player: Player): Boolean = player.flag("varbit.tob_practice_max_verzik_crabs")

    public fun toggleNoDeaths(player: Player) { player.toggle("varbit.tob_practice_no_deaths") }

    public fun toggleInfiniteHp(player: Player) { player.toggle("varbit.tob_practice_infinite_hp") }

    public fun toggleInfiniteSupplies(player: Player) { player.toggle("varbit.tob_practice_infinite_supplies") }

    public fun toggleInfinitePrayer(player: Player) { player.toggle("varbit.tob_practice_infinite_prayer") }

    public fun toggleAlwaysMaxHit(player: Player) { player.toggle("varbit.tob_practice_always_max_hit") }

    public fun toggleInfiniteSpec(player: Player) { player.toggle("varbit.tob_practice_infinite_spec") }

    public fun toggleMaxVerzikCrabs(player: Player) { player.toggle("varbit.tob_practice_max_verzik_crabs") }

    /** A world without the Theatre's pack (tests, other content) has none of these varbits: everything reads off. */
    private fun Player.flag(varbit: String): Boolean = runCatching { vars[varbit] != 0 }.getOrDefault(false)

    private fun Player.toggle(varbit: String) {
        VarPlayerIntMapSetter.set(this, varbit, if (flag(varbit)) 0 else 1)
    }

    /** A player without an account id yet (unit tests' players) isn't a bot. */
    private val Player.isRaidBot: Boolean
        get() = runCatching { accountId < 0 }.getOrDefault(false)
}
