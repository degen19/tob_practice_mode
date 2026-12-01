package org.rsmod.api.player

import org.rsmod.game.entity.Player

/**
 * Practice switches (the rotten potato's right-click), server-wide and flipped any time mid-fight:
 * - [noDeaths]: players still take every hit but never drop below 1 hitpoint.
 * - [infiniteHp]: hits on NPCs still roll and show their hitsplats, but take nothing off - hold a boss in its phase.
 * - [infiniteSupplies]: food, potions, phoenix necklaces, runes and ammo aren't used up.
 *
 * [infiniteSupplies], [alwaysMaxHit] and [infiniteSpec] are for people only: read them through [infiniteSuppliesFor],
 * [alwaysMaxHitFor] and [infiniteSpecFor], so raid bots (negative account ids) keep playing as real teams do.
 * - [nyloWaveLabels]: each nylocas shows its wave over it in its colour; `s` and the wave for a split. Off by default:
 *   the clients' Nyloer plugin draws the same labels.
 * - [nyloDeathIndicators]: as an attack that kills a nylocas is thrown, every raider's client hides it (Nylo Death
 *   Indicators, sent as the `tob_nylo_doom_*` varps); the NPC itself stays in the room and in the NPC info.
 * - [maxVerzikCrabs]: every wave of Verzik's chasing nylocas comes five strong, as in a five-man, even in a solo.
 */
public object PracticeSettings {
    @Volatile public var noDeaths: Boolean = false
    @Volatile public var infiniteHp: Boolean = false
    @Volatile public var infiniteSupplies: Boolean = false
    @Volatile public var infinitePrayer: Boolean = false
    @Volatile public var alwaysMaxHit: Boolean = false
    @Volatile public var infiniteSpec: Boolean = false
    @Volatile public var nyloWaveLabels: Boolean = false
    @Volatile public var nyloDeathIndicators: Boolean = true
    @Volatile public var maxVerzikCrabs: Boolean = false

    public fun infiniteSuppliesFor(player: Player): Boolean = infiniteSupplies && !player.isRaidBot

    public fun alwaysMaxHitFor(player: Player): Boolean = alwaysMaxHit && !player.isRaidBot

    public fun infiniteSpecFor(player: Player): Boolean = infiniteSpec && !player.isRaidBot

    private val Player.isRaidBot: Boolean
        get() = accountId < 0
}
