package org.rsmod.content.raids.tob.lobby

import org.rsmod.api.combat.commons.magic.Spellbook
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.content.raids.tob.solo.GroupSettings
import org.rsmod.content.raids.tob.solo.NyloRole
import org.rsmod.content.raids.tob.solo.SeatBook
import org.rsmod.game.entity.Player

/** One seat of a team setup: its role, its freezer spellbook option, and the gear its player or bot had on. */
data class TeamSeat(val role: NyloRole, val book: SeatBook, val gear: GearSetup?)

/** A saved team: every seat, in order, and the team's practice settings. */
data class TeamSetup(val seats: List<TeamSeat>, val settings: GroupSettings) {
    val size: Int
        get() = seats.size
}

/**
 * A leader's saved teams, [PER_SCALE] for each team size from a duo to a five, kept on their account: each a Perm
 * inventory of [SEAT_SLOTS] × [GearSetup.SIZE] slots (seat by seat) and two Perm varps, the team's config
 * ([packConfig]) and each seat's spellbook and whether its gear was saved ([packSeats]).
 */
object TeamSetups {
    const val PER_SCALE = 3
    const val MIN_SIZE = 2
    const val MAX_SIZE = 5
    private const val SEAT_SLOTS = MAX_SIZE

    private val INVS =
        listOf(
            "inv.tob_team_1", "inv.tob_team_2", "inv.tob_team_3", "inv.tob_team_4", "inv.tob_team_5", "inv.tob_team_6",
            "inv.tob_team_7", "inv.tob_team_8", "inv.tob_team_9", "inv.tob_team_10", "inv.tob_team_11", "inv.tob_team_12",
        )
    private val CONFIGS =
        listOf(
            "varp.tob_team_1_config", "varp.tob_team_2_config", "varp.tob_team_3_config", "varp.tob_team_4_config",
            "varp.tob_team_5_config", "varp.tob_team_6_config", "varp.tob_team_7_config", "varp.tob_team_8_config",
            "varp.tob_team_9_config", "varp.tob_team_10_config", "varp.tob_team_11_config", "varp.tob_team_12_config",
        )
    private val SEATS =
        listOf(
            "varp.tob_team_1_seats", "varp.tob_team_2_seats", "varp.tob_team_3_seats", "varp.tob_team_4_seats",
            "varp.tob_team_5_seats", "varp.tob_team_6_seats", "varp.tob_team_7_seats", "varp.tob_team_8_seats",
            "varp.tob_team_9_seats", "varp.tob_team_10_seats", "varp.tob_team_11_seats", "varp.tob_team_12_seats",
        )

    /** The storage index of a team size's [n]th slot. */
    fun index(size: Int, n: Int): Int {
        require(size in MIN_SIZE..MAX_SIZE && n in 0 until PER_SCALE) { "no team slot $n for a team of $size" }
        return (size - MIN_SIZE) * PER_SCALE + n
    }

    fun get(player: Player, index: Int): TeamSetup? {
        val config = player.vars[CONFIGS[index]]
        val seats = player.vars[SEATS[index]]
        val inv = player.invMap.getOrPut(INVS[index])
        return unpack(config, seats) { seat, book -> GearSetup.read(inv, seat * GearSetup.SIZE, book) }
    }

    fun save(player: Player, index: Int, setup: TeamSetup) {
        val inv = player.invMap.getOrPut(INVS[index])
        for (i in 0 until SEAT_SLOTS * GearSetup.SIZE) inv[i] = null
        setup.seats.forEachIndexed { seat, s -> s.gear?.write(inv, seat * GearSetup.SIZE) }
        VarPlayerIntMapSetter.set(player, CONFIGS[index], packConfig(setup))
        VarPlayerIntMapSetter.set(player, SEATS[index], packSeats(setup))
    }

    fun delete(player: Player, index: Int) {
        val inv = player.invMap.getOrPut(INVS[index])
        for (i in 0 until SEAT_SLOTS * GearSetup.SIZE) inv[i] = null
        VarPlayerIntMapSetter.set(player, CONFIGS[index], 0)
        VarPlayerIntMapSetter.set(player, SEATS[index], 0)
    }

    /** Bit 0 saved; 1-3 size; 4-13 each seat's role (2 bits); 14-18 each seat's freezer book; 19-26 the settings. */
    fun packConfig(setup: TeamSetup): Int {
        var packed = SetupBits.set(0, 0, 1, 1)
        packed = SetupBits.set(packed, 1, 3, setup.size)
        setup.seats.forEachIndexed { i, s ->
            packed = SetupBits.set(packed, 4 + i * 2, 2, s.role.ordinal)
            packed = SetupBits.set(packed, 14 + i, 1, s.book.ordinal)
        }
        settingFlags(setup.settings).forEachIndexed { i, on -> packed = SetupBits.set(packed, 19 + i, 1, if (on) 1 else 0) }
        return packed
    }

    /** Bits 0-9 each seat's spellbook (2 bits); 10-14 whether each seat's gear was saved. */
    fun packSeats(setup: TeamSetup): Int {
        var packed = 0
        setup.seats.forEachIndexed { i, s ->
            val gear = s.gear ?: return@forEachIndexed
            packed = SetupBits.set(packed, i * 2, 2, gear.book.ordinal)
            packed = SetupBits.set(packed, 10 + i, 1, 1)
        }
        return packed
    }

    fun unpack(config: Int, seats: Int, gear: (seat: Int, book: Spellbook) -> GearSetup): TeamSetup? {
        if (SetupBits.get(config, 0, 1) == 0) return null
        val size = SetupBits.get(config, 1, 3)
        val list =
            (0 until size).map { i ->
                val role = NyloRole.entries[SetupBits.get(config, 4 + i * 2, 2)]
                val book = SeatBook.entries[SetupBits.get(config, 14 + i, 1)]
                val saved = SetupBits.get(seats, 10 + i, 1) == 1
                TeamSeat(role, book, if (saved) gear(i, Spellbook.entries[SetupBits.get(seats, i * 2, 2)]) else null)
            }
        val flags = (0 until SETTINGS).map { SetupBits.get(config, 19 + it, 1) == 1 }
        return TeamSetup(list, settings(flags))
    }

    private const val SETTINGS = 8

    private fun settingFlags(s: GroupSettings): List<Boolean> =
        listOf(s.noDeaths, s.infiniteHp, s.infiniteSupplies, s.infinitePrayer, s.alwaysMaxHit, s.infiniteSpec, s.nyloWaveLabels, s.nyloDeathIndicators)

    private fun settings(f: List<Boolean>): GroupSettings = GroupSettings(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7])
}
