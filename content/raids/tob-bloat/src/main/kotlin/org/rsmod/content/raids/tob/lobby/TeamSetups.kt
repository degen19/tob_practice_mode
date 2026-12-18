@file:OptIn(dev.openrune.types.util.UncheckedType::class)

package org.rsmod.content.raids.tob.lobby

import org.rsmod.api.combat.commons.magic.Spellbook
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.content.raids.tob.solo.GroupSettings
import org.rsmod.content.raids.tob.solo.NyloRole
import org.rsmod.content.raids.tob.solo.SeatBook
import org.rsmod.content.raids.tob.solo.TobRoom
import org.rsmod.game.inv.InvObj
import org.rsmod.game.entity.Player

/** One seat of a team setup: its role, its freezer spellbook option, and the gear its player or bot had on. */
data class TeamSeat(val role: NyloRole, val book: SeatBook, val gear: GearSetup?)

/** A saved team: every seat, in order, the team's practice settings, each room's planned gear and its trades and drops. */
data class TeamSetup(
    val seats: List<TeamSeat>,
    val settings: GroupSettings,
    val rooms: Map<TobRoom, List<GearSetup?>> = emptyMap(),
    val moves: List<TeamMove> = emptyList(),
    /** Each seat's rune pouch by tab ([pouchKey]: 0 the lobby, then each room), four slots. */
    val pouches: Map<Int, List<List<InvObj?>>> = emptyMap(),
    /** Its name, description and kind ([KINDS]: none, Speed or Money), as the team library lists it. */
    val name: String = "",
    val desc: String = "",
    val kind: Int = 0,
    /** When it was last saved (epoch ms; 0: never), and whether it's starred in the Team Library. */
    val saved: Long = 0,
    val fav: Boolean = false,
) {
    fun pouch(key: Int, seat: Int): List<InvObj?>? = pouches[key]?.getOrNull(seat)

    fun withPouch(key: Int, seat: Int, pouch: List<InvObj?>?): TeamSetup {
        val list: MutableList<List<InvObj?>> = (pouches[key] ?: List(size) { emptyList<InvObj?>() }).toMutableList()
        while (list.size < size) list.add(emptyList())
        list[seat] = pouch ?: emptyList()
        return copy(pouches = pouches + (key to list))
    }

    companion object {
        const val POUCH = 4
        val KINDS = listOf("", "Speed", "Money")

        fun pouchKey(room: TobRoom?): Int = if (room == null) 0 else room.ordinal + 1
    }

    val size: Int
        get() = seats.size

    /** The gear seat [seat] plans to wear into [room] (null: as it left the room before). */
    fun planned(room: TobRoom, seat: Int): GearSetup? = rooms[room]?.getOrNull(seat)

    fun withRoomGear(room: TobRoom, seat: Int, gear: GearSetup?): TeamSetup {
        val list = (rooms[room] ?: List(size) { null }).toMutableList()
        while (list.size < size) list += null
        list[seat] = gear
        return copy(rooms = rooms + (room to list))
    }
}

/**
 * Before [room] starts, seat [from] hands seat [to] [count] of [obj] ([to] is [DROP]: it drops them at its feet; [from] is
 * [DROP]: [to] picks them up from the floor of the room before, where they were dropped).
 */
data class TeamMove(val room: TobRoom, val from: Int, val to: Int, val obj: Int, val count: Int) {
    companion object {
        const val DROP = 7
    }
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

    fun sizeOf(index: Int): Int = index / PER_SCALE + MIN_SIZE

    fun slotOf(index: Int): Int = index % PER_SCALE

    /** Stars (or unstars) a saved team without touching the rest of it. */
    fun setFav(player: Player, index: Int, fav: Boolean) = setMeta(player, index, 4, if (fav) "1" else "0")

    /** A saved team's kind ([TeamSetup.KINDS]) without touching the rest of it. */
    fun setKind(player: Player, index: Int, kind: Int) = setMeta(player, index, 2, kind.toString())

    private fun setMeta(player: Player, index: Int, field: Int, value: String) {
        val meta = HashMap(player.attr[META] ?: emptyMap())
        val parts = (meta[index.toString()]?.split(META_SEP) ?: emptyList()).toMutableList()
        while (parts.size < 5) parts += if (parts.size == 2 || parts.size == 3 || parts.size == 4) "0" else ""
        parts[field] = value
        meta[index.toString()] = parts.joinToString(META_SEP)
        player.attr[META] = meta
    }

    fun get(player: Player, index: Int): TeamSetup? {
        val config = player.vars[CONFIGS[index]]
        val seats = player.vars[SEATS[index]]
        val inv = player.invMap.getOrPut(INVS[index])
        val base = unpack(config, seats) { seat, book -> GearSetup.read(inv, seat * GearSetup.SIZE, book) } ?: return null
        val roomInv = player.invMap.getOrPut(ROOM_INVS[index])
        val mask = player.vars[ROOM_VARPS[index]]
        val rooms =
            ROOMS.withIndex().associate { (r, room) ->
                room to List(base.size) { seat ->
                    if (SetupBits.get(mask, r * SEAT_SLOTS + seat, 1) == 0) null
                    else GearSetup.read(roomInv, (r * SEAT_SLOTS + seat) * GearSetup.SIZE, base.seats[seat].gear?.book ?: Spellbook.Standard)
                }
            }.filterValues { list -> list.any { it != null } }
        val moveInv = player.invMap.getOrPut(MOVE_INVS[index])
        val moves = (0 until MAX_MOVES).mapNotNull { moveInv[it]?.let(::unpackMove) }
        val pouchInv = player.invMap.getOrPut(POUCH_INVS[index])
        val pouches =
            (0 until POUCH_TABS).associateWith { key -> List(base.size) { seat -> List(TeamSetup.POUCH) { pouchInv[(key * SEAT_SLOTS + seat) * TeamSetup.POUCH + it] } } }
                .filterValues { seats -> seats.any { slots -> slots.any { it != null } } }
        val meta = player.attr[META]?.get(index.toString())?.split(META_SEP)
        return base.copy(rooms = rooms, moves = moves, pouches = pouches, name = meta?.getOrNull(0).orEmpty(), desc = meta?.getOrNull(1).orEmpty(), kind = meta?.getOrNull(2)?.toIntOrNull() ?: 0, saved = meta?.getOrNull(3)?.toLongOrNull() ?: 0, fav = meta?.getOrNull(4) == "1")
    }

    fun save(player: Player, index: Int, setup: TeamSetup) {
        val inv = player.invMap.getOrPut(INVS[index])
        for (i in 0 until SEAT_SLOTS * GearSetup.SIZE) inv[i] = null
        setup.seats.forEachIndexed { seat, s -> s.gear?.write(inv, seat * GearSetup.SIZE) }
        VarPlayerIntMapSetter.set(player, CONFIGS[index], packConfig(setup))
        VarPlayerIntMapSetter.set(player, SEATS[index], packSeats(setup))
        val roomInv = player.invMap.getOrPut(ROOM_INVS[index])
        for (i in 0 until ROOM_SLOTS) roomInv[i] = null
        var mask = 0
        for ((r, room) in ROOMS.withIndex()) {
            for ((seat, gear) in setup.rooms[room].orEmpty().withIndex()) {
                if (gear == null || seat >= SEAT_SLOTS) continue
                gear.write(roomInv, (r * SEAT_SLOTS + seat) * GearSetup.SIZE)
                mask = SetupBits.set(mask, r * SEAT_SLOTS + seat, 1, 1)
            }
        }
        VarPlayerIntMapSetter.set(player, ROOM_VARPS[index], mask)
        val moveInv = player.invMap.getOrPut(MOVE_INVS[index])
        for (i in 0 until MAX_MOVES) moveInv[i] = setup.moves.getOrNull(i)?.let(::packMove)
        val meta = HashMap(player.attr[META] ?: emptyMap())
        meta[index.toString()] = listOf(setup.name, setup.desc, setup.kind.toString(), setup.saved.toString(), if (setup.fav) "1" else "0").joinToString(META_SEP)
        player.attr[META] = meta
        val pouchInv = player.invMap.getOrPut(POUCH_INVS[index])
        for (i in 0 until POUCH_TABS * SEAT_SLOTS * TeamSetup.POUCH) pouchInv[i] = null
        for ((key, seats) in setup.pouches) {
            if (key !in 0 until POUCH_TABS) continue
            for ((seat, slots) in seats.withIndex()) for ((i, o) in slots.take(TeamSetup.POUCH).withIndex()) if (seat < SEAT_SLOTS) pouchInv[(key * SEAT_SLOTS + seat) * TeamSetup.POUCH + i] = o
        }
    }

    fun delete(player: Player, index: Int) {
        val inv = player.invMap.getOrPut(INVS[index])
        for (i in 0 until SEAT_SLOTS * GearSetup.SIZE) inv[i] = null
        VarPlayerIntMapSetter.set(player, CONFIGS[index], 0)
        VarPlayerIntMapSetter.set(player, SEATS[index], 0)
        val roomInv = player.invMap.getOrPut(ROOM_INVS[index])
        for (i in 0 until ROOM_SLOTS) roomInv[i] = null
        VarPlayerIntMapSetter.set(player, ROOM_VARPS[index], 0)
        val moveInv = player.invMap.getOrPut(MOVE_INVS[index])
        for (i in 0 until MAX_MOVES) moveInv[i] = null
        val pouchInv = player.invMap.getOrPut(POUCH_INVS[index])
        for (i in 0 until POUCH_TABS * SEAT_SLOTS * TeamSetup.POUCH) pouchInv[i] = null
        player.attr[META]?.let { m -> player.attr[META] = HashMap(m).apply { remove(index.toString()) } }
    }

    /** The rooms a team plans gear for, in raid order ([TobRoom.MAIDEN] first). */
    val ROOMS = TobRoom.entries.toList()
    const val MAX_MOVES = 32
    private const val MAX_MOVE_COUNT = (1 shl 22) - 1
    private val ROOM_SLOTS = TobRoom.entries.size * SEAT_SLOTS * GearSetup.SIZE

    /** A trade or drop as a stored obj: the item itself, its count holding room, giver and taker (3 bits each) and how many. */
    fun packMove(move: TeamMove): InvObj {
        var packed = SetupBits.set(0, 0, 3, move.room.ordinal)
        packed = SetupBits.set(packed, 3, 3, move.from)
        packed = SetupBits.set(packed, 6, 3, move.to)
        packed = SetupBits.set(packed, 9, 22, move.count.coerceIn(1, MAX_MOVE_COUNT))
        return InvObj(move.obj, packed)
    }

    fun unpackMove(obj: InvObj): TeamMove? {
        val room = TobRoom.entries.getOrNull(SetupBits.get(obj.count, 0, 3)) ?: return null
        return TeamMove(room, SetupBits.get(obj.count, 3, 3), SetupBits.get(obj.count, 6, 3), obj.id, SetupBits.get(obj.count, 9, 22))
    }

    private val ROOM_INVS =
        listOf(
            "inv.tob_team_1_rooms", "inv.tob_team_2_rooms", "inv.tob_team_3_rooms", "inv.tob_team_4_rooms",
            "inv.tob_team_5_rooms", "inv.tob_team_6_rooms", "inv.tob_team_7_rooms", "inv.tob_team_8_rooms",
            "inv.tob_team_9_rooms", "inv.tob_team_10_rooms", "inv.tob_team_11_rooms", "inv.tob_team_12_rooms",
        )
    private val MOVE_INVS =
        listOf(
            "inv.tob_team_1_moves", "inv.tob_team_2_moves", "inv.tob_team_3_moves", "inv.tob_team_4_moves",
            "inv.tob_team_5_moves", "inv.tob_team_6_moves", "inv.tob_team_7_moves", "inv.tob_team_8_moves",
            "inv.tob_team_9_moves", "inv.tob_team_10_moves", "inv.tob_team_11_moves", "inv.tob_team_12_moves",
        )
    private val POUCH_TABS = TobRoom.entries.size + 1

    /** Each saved team's name, description and kind (text no varp holds): a persisted attribute by storage index. */
    private val META = org.rsmod.api.attr.AttributeKey<MutableMap<String, String>>(persistenceKey = "tob_team_meta")
    private const val META_SEP = "\u0001"
    private val POUCH_INVS =
        listOf(
            "inv.tob_team_1_pouch", "inv.tob_team_2_pouch", "inv.tob_team_3_pouch", "inv.tob_team_4_pouch",
            "inv.tob_team_5_pouch", "inv.tob_team_6_pouch", "inv.tob_team_7_pouch", "inv.tob_team_8_pouch",
            "inv.tob_team_9_pouch", "inv.tob_team_10_pouch", "inv.tob_team_11_pouch", "inv.tob_team_12_pouch",
        )
    private val ROOM_VARPS =
        listOf(
            "varp.tob_team_1_rooms", "varp.tob_team_2_rooms", "varp.tob_team_3_rooms", "varp.tob_team_4_rooms",
            "varp.tob_team_5_rooms", "varp.tob_team_6_rooms", "varp.tob_team_7_rooms", "varp.tob_team_8_rooms",
            "varp.tob_team_9_rooms", "varp.tob_team_10_rooms", "varp.tob_team_11_rooms", "varp.tob_team_12_rooms",
        )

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
