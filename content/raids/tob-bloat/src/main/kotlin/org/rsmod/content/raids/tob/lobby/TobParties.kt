package org.rsmod.content.raids.tob.lobby

import jakarta.inject.Singleton
import org.rsmod.content.raids.tob.solo.NyloRole
import org.rsmod.content.raids.tob.solo.SeatBook
import org.rsmod.content.raids.tob.solo.TobGroup
import org.rsmod.content.raids.tob.solo.TobSeat

/**
 * A lobby party: its leader, who else has joined (in join order), and its party board listing: who's applied, who the
 * leader has turned away, and the leader's preferred size and level.
 */
class TobParty(var leader: String) {
    val members = arrayListOf(leader)
    val applicants = LinkedHashSet<String>()
    /** Rejected or kicked: they can't apply again until the leader unblocks them. */
    val blocked = HashSet<String>()
    /** On the party board (made there; Build Team on your own doesn't list you). */
    var listed = false
    var listedAt = 0
    var preferredSize = 0
    var preferredLevel = 0
    /** Whether people outside the party may spectate its raid (the leader's switch at the party board). */
    var allowSpectators = true
    /** The leader's team setup loaded for this party: members can Load Set from its seats at the gear rack. */
    var teamSetup: TeamSetup? = null
    /** The saved slot [teamSetup] was loaded from or last saved to (-1: none), for Save team's overwrite. */
    var teamSlot = -1
    var group: TobGroup = defaultGroup(leader, listOf(leader))
    /** Everyone stood up at Assign Roles: every seat a bot, the party watching them from outside the barrier. */
    var watching = false

    /** Re-seats everyone after the party changes: people keep their seat where they can, newcomers take the first bot seats. */
    fun reseat() {
        val roles = group.roles.takeIf { it.size >= members.size } ?: TobGroup.standardRoles(members.size)
        val seats =
            roles.mapIndexed { i, role ->
                val old = group.seats.getOrNull(i)
                TobSeat(role, old?.person?.takeIf { it in members }, old?.book ?: SeatBook.Standard)
            }.toMutableList()
        val waiting = ArrayDeque(if (watching) emptyList() else members.filter { name -> seats.none { it.person == name } })
        for (i in seats.indices) if (seats[i].person == null && waiting.isNotEmpty()) seats[i] = seats[i].copy(person = waiting.removeFirst())
        group = group.copy(leader = leader, seats = seats)
    }

    companion object {
        fun defaultGroup(leader: String, people: List<String>): TobGroup {
            val roles = TobGroup.standardRoles(maxOf(NyloRole.TRIO.size, people.size))
            return TobGroup(leader, roles.mapIndexed { i, role -> TobSeat(role, people.getOrNull(i)) })
        }
    }
}

/** Every party in the lobby, by member. */
@Singleton
class TobParties {
    private val byMember = HashMap<String, TobParty>()

    operator fun get(username: String): TobParty? = byMember[username]

    fun own(username: String): TobParty = byMember.getOrPut(username) { TobParty(username) }

    fun join(party: TobParty, username: String): Boolean {
        if (party.members.size >= TobGroup.MAX_SIZE) return false
        leave(username)
        party.members += username
        for (other in parties()) other.applicants -= username
        byMember[username] = party
        party.reseat()
        return true
    }

    /** Takes [username] out of their party; a leader leaving hands it to the next to have joined. */
    fun leave(username: String): TobParty? {
        val party = byMember.remove(username) ?: return null
        party.members -= username
        if (party.members.isEmpty()) return party
        if (party.leader == username) party.leader = party.members.first()
        party.reseat()
        return party
    }

    fun partyLedBy(leader: String): TobParty? = byMember[leader]?.takeIf { it.leader == leader }

    /** In a party for the board's purposes: one that's listed, or anyone else's company. */
    fun inParty(username: String): Boolean = byMember[username]?.let { it.listed || it.members.size > 1 } ?: false

    /** The parties on the board, oldest first. */
    fun listed(): List<TobParty> = parties().filter { it.listed }.sortedBy { it.listedAt }

    /** Makes [username] a listed party, led by them (their Build Team party, if they had one alone). */
    fun make(username: String, now: Int): TobParty? {
        if (inParty(username)) return null
        return own(username).apply {
            listed = true
            listedAt = now
        }
    }

    fun apply(party: TobParty, username: String): Applied =
        when {
            username in party.members -> Applied.AlreadyIn
            inParty(username) -> Applied.InAnotherParty
            username in party.blocked -> Applied.Blocked
            party.members.size >= TobGroup.MAX_SIZE -> Applied.Full
            else -> {
                party.applicants += username
                Applied.Applied
            }
        }

    /** Turns [username] away: off the applicants and blocked from applying again. */
    fun reject(party: TobParty, username: String) {
        party.applicants -= username
        party.blocked += username
    }

    /** Takes [username] out of [party] and blocks them from applying again. */
    fun kick(party: TobParty, username: String): Boolean {
        if (username !in party.members || username == party.leader) return false
        leave(username)
        party.blocked += username
        return true
    }

    /** Ends [party]: everyone leaves it. Returns who was in it. */
    fun disband(party: TobParty): List<String> {
        val was = party.members.toList()
        for (name in was) byMember.remove(name)
        party.members.clear()
        party.applicants.clear()
        party.listed = false
        return was
    }

    private fun parties(): Set<TobParty> = byMember.values.toCollection(LinkedHashSet())

    enum class Applied { Applied, AlreadyIn, InAnotherParty, Blocked, Full }
}
