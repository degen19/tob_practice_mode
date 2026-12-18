package org.rsmod.api.player

import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.game.entity.Player

/**
 * Practice switches (the rotten potato's right-click), each player's own:
 * - [noDeaths]: the player still takes every hit but never drops below 1 hitpoint.
 * - [infiniteHp]: the player's hits on NPCs still roll and show their hitsplats, but take nothing off.
 * - [infiniteSuppliesFor], [infinitePrayer], [alwaysMaxHitFor], [infiniteSpecFor]: for the player themself; raid bots
 *   (negative account ids) never get them, so they keep playing as real teams do.
 * - [nyloWaveLabels], [nyloDeathIndicators], [maxVerzikCrabs], [allVerzikCrabs]: a whole room's, so a room reads its leader's.
 * - [nyloBotTomeSpec]: the Nylocas bots throw Zorya's flow as Blert's teams do (the wave 26 west big).
 */
public object PracticeSettings {
    /** Test runs (`TOB_NODEATH` and the bot harnesses): everyone as if they had deaths off. */
    @Volatile public var forceNoDeaths: Boolean = false

    /** Set by the raids: whether a player's prayer doesn't drain where they are now (a practice that freezes it). */
    @Volatile public var prayerHeld: (Player) -> Boolean = { false }

    @Volatile public var nyloBotTomeSpec: Boolean = true

    public fun noDeaths(player: Player): Boolean = forceNoDeaths || player.flag("varbit.tob_practice_no_deaths")

    public fun infiniteHp(player: Player): Boolean = player.flag("varbit.tob_practice_infinite_hp")

    public fun infiniteSuppliesFor(player: Player): Boolean = !player.isRaidBot && player.flag("varbit.tob_practice_infinite_supplies")

    public fun infinitePrayer(player: Player): Boolean = !player.isRaidBot && player.flag("varbit.tob_practice_infinite_prayer")

    public fun alwaysMaxHitFor(player: Player): Boolean = !player.isRaidBot && player.flag("varbit.tob_practice_always_max_hit")

    public fun infiniteSpecFor(player: Player): Boolean = !player.isRaidBot && player.flag("varbit.tob_practice_infinite_spec")

    public fun nyloWaveLabels(player: Player): Boolean = player.flag("varbit.tob_practice_wave_labels")

    public fun nyloDeathIndicators(player: Player): Boolean = !player.flag("varbit.tob_practice_no_death_indicators")

    public fun maxVerzikCrabs(player: Player): Boolean = player.flag("varbit.tob_practice_max_verzik_crabs")

    public fun allVerzikCrabs(player: Player): Boolean = player.flag("varbit.tob_practice_all_verzik_crabs")

    /** The Impish whistle's override: their thralls rise as imps (looks and sounds only). */
    public fun impThralls(player: Player): Boolean = player.flag("varbit.tob_practice_imp_thralls")

    public fun toggleImpThralls(player: Player) { player.toggle("varbit.tob_practice_imp_thralls") }

    public fun toggleNoDeaths(player: Player) { player.toggle("varbit.tob_practice_no_deaths") }

    public fun toggleInfiniteHp(player: Player) { player.toggle("varbit.tob_practice_infinite_hp") }

    public fun toggleInfiniteSupplies(player: Player) { player.toggle("varbit.tob_practice_infinite_supplies") }

    public fun toggleInfinitePrayer(player: Player) { player.toggle("varbit.tob_practice_infinite_prayer") }

    public fun toggleAlwaysMaxHit(player: Player) { player.toggle("varbit.tob_practice_always_max_hit") }

    public fun toggleInfiniteSpec(player: Player) { player.toggle("varbit.tob_practice_infinite_spec") }

    public fun toggleNyloWaveLabels(player: Player) { player.toggle("varbit.tob_practice_wave_labels") }

    public fun toggleNyloDeathIndicators(player: Player) { player.toggle("varbit.tob_practice_no_death_indicators") }

    public fun toggleMaxVerzikCrabs(player: Player) { player.toggle("varbit.tob_practice_max_verzik_crabs") }

    public fun toggleAllVerzikCrabs(player: Player) { player.toggle("varbit.tob_practice_all_verzik_crabs") }

    /** A world without the Theatre's pack (tests, other content) has none of these varbits: everything reads off. */
    private fun Player.flag(varbit: String): Boolean = runCatching { vars[varbit] != 0 }.getOrDefault(false)

    private fun Player.toggle(varbit: String) {
        VarPlayerIntMapSetter.set(this, varbit, if (flag(varbit)) 0 else 1)
    }

    /** A player without an account id yet (unit tests' players) isn't a bot. */
    private val Player.isRaidBot: Boolean
        get() = runCatching { accountId < 0 }.getOrDefault(false)
}
