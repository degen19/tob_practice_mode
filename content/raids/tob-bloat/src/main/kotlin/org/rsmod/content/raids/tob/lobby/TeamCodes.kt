@file:OptIn(dev.openrune.types.util.UncheckedType::class)

package org.rsmod.content.raids.tob.lobby

import java.io.File
import java.security.MessageDigest
import org.rsmod.api.combat.commons.magic.Spellbook
import org.rsmod.content.raids.tob.solo.TobRoom
import org.rsmod.game.inv.InvObj

/**
 * Team share codes (the Team Library's Export code and Import code, Build Team's Copy setup): a whole team is too long
 * to type, so it's kept on the server under a short code made from its contents, and the code is what's passed around.
 */
object TeamCodes {
    private const val DIR = ".data/team-codes"
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val LENGTH = 6

    fun export(team: TeamSetup, dir: File = File(DIR)): String {
        val text = encode(team.copy(saved = 0, fav = false))
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        val code = (0 until LENGTH).map { ALPHABET[(digest[it].toInt() and 0xff) % ALPHABET.length] }.joinToString("")
        dir.mkdirs()
        File(dir, "$code.txt").writeText(text)
        return code
    }

    /** The team under [code], or null when there's none (or it doesn't read). */
    fun import(code: String, dir: File = File(DIR)): TeamSetup? {
        val clean = code.trim().uppercase().filter { it in ALPHABET }
        if (clean.length != LENGTH) return null
        val file = File(dir, "$clean.txt")
        if (!file.isFile) return null
        return runCatching { decode(file.readText()) }.getOrNull()
    }

    private fun obj(o: InvObj?): String = if (o == null) "" else "${o.id}x${o.count}"

    private fun obj(s: String): InvObj? {
        if (s.isEmpty()) return null
        val (id, n) = s.split('x').map { it.toInt() }
        require(id >= 0 && n > 0)
        return InvObj(id, n)
    }

    private fun gear(g: GearSetup): String = "${g.book.ordinal};" + (g.worn + g.pack).joinToString(",") { obj(it) }

    private fun gear(s: String): GearSetup {
        val book = Spellbook.entries[s.substringBefore(';').toInt()]
        val slots = s.substringAfter(';').split(',').map { obj(it) }
        require(slots.size == GearSetup.SIZE)
        return GearSetup(slots.take(GearSetup.WORN), slots.drop(GearSetup.WORN), book)
    }

    private fun esc(s: String): String = s.replace("\\", "").replace("\n", " ").replace("|", "/")

    fun encode(team: TeamSetup): String = buildString {
        appendLine("v1|${TeamSetups.packConfig(team)}|${TeamSetups.packSeats(team)}|${esc(team.name)}|${esc(team.desc)}|${team.kind}")
        team.seats.forEachIndexed { i, s -> s.gear?.let { appendLine("S|$i|${gear(it)}") } }
        for ((room, list) in team.rooms) list.forEachIndexed { i, g -> if (g != null) appendLine("R|${room.ordinal}|$i|${gear(g)}") }
        for (m in team.moves) appendLine("M|${m.room.ordinal}|${m.from}|${m.to}|${m.obj}|${m.count}")
        for ((key, seats) in team.pouches) seats.forEachIndexed { i, p -> if (p.any { it != null }) appendLine("P|$key|$i|${p.joinToString(",") { obj(it) }}") }
    }

    fun decode(text: String): TeamSetup {
        val lines = text.lines().filter { it.isNotBlank() }.map { it.split('|') }
        val head = lines.first()
        require(head[0] == "v1")
        val gears = lines.filter { it[0] == "S" }.associate { it[1].toInt() to gear(it[2]) }
        val base = TeamSetups.unpack(head[1].toInt(), head[2].toInt()) { seat, _ -> gears[seat] ?: GearSetup(List(GearSetup.WORN) { null }, List(GearSetup.PACK) { null }, Spellbook.Standard) }
        requireNotNull(base)
        val rooms = HashMap<TobRoom, MutableList<GearSetup?>>()
        for (l in lines.filter { it[0] == "R" }) {
            val list = rooms.getOrPut(TobRoom.entries[l[1].toInt()]) { MutableList(base.size) { null } }
            val seat = l[2].toInt()
            if (seat in list.indices) list[seat] = gear(l[3])
        }
        val moves = lines.filter { it[0] == "M" }.map { TeamMove(TobRoom.entries[it[1].toInt()], it[2].toInt(), it[3].toInt(), it[4].toInt(), it[5].toInt()) }
            .filter { (it.from in 0 until base.size || it.from == TeamMove.DROP) && (it.to in 0 until base.size || it.to == TeamMove.DROP) && !(it.from == TeamMove.DROP && it.to == TeamMove.DROP) && it.count > 0 }.take(TeamSetups.MAX_MOVES)
        val pouches = HashMap<Int, MutableList<List<InvObj?>>>()
        for (l in lines.filter { it[0] == "P" }) {
            val list = pouches.getOrPut(l[1].toInt()) { MutableList(base.size) { emptyList() } }
            val seat = l[2].toInt()
            if (seat in list.indices) list[seat] = l[3].split(',').map { obj(it) }.take(TeamSetup.POUCH)
        }
        return base.copy(rooms = rooms, moves = moves, pouches = pouches, name = head.getOrElse(3) { "" }, desc = head.getOrElse(4) { "" }, kind = head.getOrNull(5)?.toIntOrNull()?.coerceIn(0, TeamSetup.KINDS.size - 1) ?: 0)
    }
}
