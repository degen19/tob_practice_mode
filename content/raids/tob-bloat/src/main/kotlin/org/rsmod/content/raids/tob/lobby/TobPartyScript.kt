package org.rsmod.content.raids.tob.lobby

import dev.openrune.definition.type.widget.IfEvent
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import jakarta.inject.Inject
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stat.baseAttackLvl
import org.rsmod.api.player.stat.baseDefenceLvl
import org.rsmod.api.player.stat.baseHitpointsLvl
import org.rsmod.api.player.stat.baseMagicLvl
import org.rsmod.api.player.stat.basePrayerLvl
import org.rsmod.api.player.stat.baseRangedLvl
import org.rsmod.api.player.stat.baseStrengthLvl
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.api.player.vars.intVarBit
import org.rsmod.api.script.onOpNpc1
import org.rsmod.api.script.onOpNpc2
import org.rsmod.api.script.onOpNpc3
import org.rsmod.api.script.onPlayerLogin
import org.rsmod.api.spells.autocast.MagicSpellbookManager
import org.rsmod.api.script.onPlayerLogout
import org.rsmod.content.raids.tob.solo.SeatBook
import org.rsmod.content.raids.tob.solo.SoloRaids
import org.rsmod.content.raids.tob.solo.TobGroup
import org.rsmod.content.raids.tob.solo.TobSeat
import org.rsmod.game.MapClock
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.PlayerList
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

/**
 * Grouping in the lobby: the party board (the game's own Theatre of Blood party list and party details windows, see
 * [board]), and Mr. Mordaut's Build Team, which sets the party's [TobGroup] (size, who sits where, each freezer's spellbook) and its mode (the
 * leader's, for the whole party) and gears up its bots to follow the leader round the hall in single file.
 */
class TobPartyScript
@Inject
constructor(
    private val parties: TobParties,
    private val players: PlayerList,
    private val raids: SoloRaids,
    private val clock: MapClock,
    private val spellbooks: MagicSpellbookManager,
) : PluginScript() {
    private var Player.friendsFilter by intVarBit("varbit.tob_lobby_friends_filter")
    override fun ScriptContext.startup() {
        onOpNpc1(TobLobby.BOARD) { board() }
        onOpNpc2(TobLobby.BOARD) { spectateMenu() }
        onOpNpc3(TobLobby.BOARD) { spectatorSwitch() }
        raids.allowsSpectators = { room -> parties[room.owner.username]?.allowSpectators ?: true }
        onPlayerLogin { showParty(player) }
        for (form in TobLobby.TEACHER_FORMS) {
            onOpNpc1(form) { buildTeam() }
            onOpNpc2(form) { raids.switchMode(player) }
        }
        raids.teamOf = { player -> parties[player.username]?.takeIf { it.leader == player.username }?.group }
        raids.partyOf = { player -> parties[player.username]?.takeIf { it.members.size > 1 }?.let { party -> party.members.mapNotNull(::online).sortedBy { it.username != party.leader } } }
        onPlayerLogout { leave(player) }
    }

    private fun online(name: String): Player? = players.firstOrNull { it.username.equals(name, ignoreCase = true) }

    /**
     * The party board, on Jagex's own windows: the party list (`tob_partylist`) and a party's details
     * (`tob_partydetails`). The server fills them with the game's own scripts and waits on their pause buttons, as the
     * game does: a line opens that party; Make party / My party, Refresh and the Friends/Clan filter sit under the
     * list; in a party's details the leader accepts, rejects or kicks, sets the preferred size, level and mode, and
     * disbands; others apply, withdraw or leave.
     */
    private suspend fun ProtectedAccess.board() {
        var viewing: TobParty? = null
        while (true) {
            val party = viewing
            if (party == null) {
                val shown = showList()
                val input = pauseButton()
                viewing =
                    when (input.component.removePrefix("component.")) {
                        LIST -> shown.getOrNull(input.subcomponent) ?: continue
                        CONTENTS ->
                            when (input.subcomponent) {
                                LIST_MY_PARTY -> myParty() ?: continue
                                LIST_FILTER -> {
                                    player.friendsFilter = 1 - player.friendsFilter
                                    continue
                                }
                                else -> continue
                            }
                        else -> return
                    }
            } else {
                if (party.members.isEmpty()) {
                    viewing = null
                    continue
                }
                val applicants = showDetails(party)
                val input = pauseButton()
                if (input.component.removePrefix("component.") != UNIVERSE) return
                viewing = onDetails(party, input.subcomponent, applicants)
            }
        }
    }

    /** Spectate: the raids going on now; pick one to watch it unseen (parties that turned spectators off aren't listed). */
    private suspend fun ProtectedAccess.spectateMenu() {
        val rooms = raids.byOwner.values.filter { it.owner !== player && player !in it.helpers && raids.allowsSpectators(it) }.take(MAX_SPECTATE)
        if (rooms.isEmpty()) return mes("There are no raids to spectate right now.")
        val pick = menu("Spectate which raid?", *rooms.map { "${it.owner.displayName}'s party (${1 + it.helpers.size}) - ${it.id.label}" }.toTypedArray())
        val room = rooms.getOrNull(pick) ?: return
        raids.spectate?.invoke(player, room, this)?.let { mes(it) }
    }

    /** Spectators: your party's leader turns spectating your raid on or off. */
    private fun ProtectedAccess.spectatorSwitch() {
        val party = parties[player.username]?.takeIf { parties.inParty(player.username) } ?: return mes("Make a party first: its leader decides whether others may spectate its raid.")
        if (party.leader != player.username) return mes("Only ${online(party.leader)?.displayName ?: party.leader}, your party's leader, decides that.")
        party.allowSpectators = !party.allowSpectators
        tell(party, if (party.allowSpectators) "Others may now spectate your party's raid." else "Spectators are now turned off for your party's raid.")
        if (!party.allowSpectators) raids.byOwner[party.leader]?.let { room -> for (s in room.spectators.toList()) raids.sendSpectatorHome?.invoke(s, "The party you were spectating turned spectators off.") }
    }

    /** Your own party, or a new one listed on the board with you leading it. */
    private fun ProtectedAccess.myParty(): TobParty? {
        if (parties.inParty(player.username)) return parties[player.username]
        val party = parties.make(player.username, clock.cycle) ?: return null
        showParty(player)
        mes("You make a party. Others can apply to join it at the board.")
        return party
    }

    private fun ProtectedAccess.showList(): List<TobParty> {
        val listed = parties.listed().take(LIST_LINES)
        ifOpenMainModal("interface.tob_partylist")
        ifSetEvents("component.$LIST", 0 until LIST_LINES, IfEvent.PauseButton)
        ifSetEvents("component.$CONTENTS", 0..LIST_FILTER, IfEvent.PauseButton)
        for (line in 0 until LIST_LINES) script(ADD_LINE, line, listed.getOrNull(line)?.let(::listLine) ?: "")
        return listed
    }

    /** One party on the list: leader, the other four seats, members, preferred size and level, mode, age. */
    private fun listLine(party: TobParty): String {
        val names = party.members.map { online(it)?.displayName ?: it }
        val others = (1 until TobGroup.MAX_SIZE).map { names.getOrNull(it) ?: "" }
        val fields = listOf(names.first()) + others + listOf(party.members.size, party.preferredSize, party.preferredLevel, modeName(party), clock.cycle - party.listedAt)
        return fields.joinToString("|")
    }

    /** Opens [party]'s details as [player] sees them; returns its applicants in the order shown. */
    private fun ProtectedAccess.showDetails(party: TobParty): List<String> {
        val role = roleIn(party)
        val applicants = party.applicants.take(MAX_APPLICANTS)
        ifOpenMainModal("interface.tob_partydetails")
        ifSetEvents("component.$UNIVERSE", 0 until DETAILS_SUBS, IfEvent.PauseButton)
        // all five member rows, empty ones too: the applicant rows sit below them (tob_partydetails_addapplicant
        // places and sizes its list from the row count less five)
        val members = party.members.toList()
        for (seat in 0 until TobGroup.MAX_SIZE) script(ADD_MEMBER, role, members.getOrNull(seat)?.let(::record) ?: EMPTY_ROW)
        for (name in applicants) script(ADD_APPLICANT, record(name))
        val entry = online(party.leader)?.let(raids::isEntry) == true
        script(FINALISE, role, party.preferredSize, party.preferredLevel, if (entry) MODE_ENTRY else MODE_NORMAL)
        return applicants
    }

    /** What [party]'s details let [player] do: 2 lead it, 1 a member, 3 applied, 4 in another party, 0 may apply. */
    private fun ProtectedAccess.roleIn(party: TobParty): Int {
        val me = player.username
        return when {
            party.leader == me -> ROLE_LEADER
            me in party.members -> ROLE_MEMBER
            me in party.applicants -> ROLE_APPLICANT
            parties.inParty(me) -> ROLE_ELSEWHERE
            else -> ROLE_MAY_APPLY
        }
    }

    /** A row of the details: name, combat level, then attack, strength, ranged, magic, defence, Hitpoints, prayer, runs. */
    private fun record(name: String): String {
        val p = online(name) ?: return listOf(name).plus(List(9) { "" }).joinToString("|")
        val stats = listOf(p.combatLevel, p.baseAttackLvl, p.baseStrengthLvl, p.baseRangedLvl, p.baseMagicLvl, p.baseDefenceLvl, p.baseHitpointsLvl, p.basePrayerLvl)
        return (listOf(p.displayName) + stats + listOf("")).joinToString("|")
    }

    /** A click in [party]'s details; returns the party to show next (null: back to the list). */
    private suspend fun ProtectedAccess.onDetails(party: TobParty, sub: Int, applicants: List<String>): TobParty? {
        val leads = party.leader == player.username
        when (sub) {
            DETAILS_BACK -> return null
            DETAILS_REFRESH -> return party
            DETAILS_ACTION -> return action(party)
        }
        if (!leads) return party
        when (sub) {
            DETAILS_UNBLOCK -> {
                party.blocked.clear()
                mes("Anyone your party turned away may apply again.")
            }
            DETAILS_SIZE -> party.preferredSize = countDialog("Preferred party size (0 for any):").coerceIn(0, TobGroup.MAX_SIZE)
            DETAILS_LEVEL -> party.preferredLevel = countDialog("Preferred combat level (0 for any):").coerceIn(0, MAX_COMBAT)
            DETAILS_MODE -> raids.switchMode(player)
            in KICK until KICK + TobGroup.MAX_SIZE -> {
                val slot = sub - KICK
                if (slot == 0) {
                    leave(player)
                    return null
                }
                kick(party, party.members.getOrNull(slot) ?: return party)
            }
            in ACCEPT until ACCEPT + MAX_APPLICANTS -> accept(party, applicants.getOrNull(sub - ACCEPT) ?: return party)
            in REJECT until REJECT + MAX_APPLICANTS -> {
                val name = applicants.getOrNull(sub - REJECT) ?: return party
                parties.reject(party, name)
                online(name)?.mes("Your application to ${player.displayName}'s party was declined.")
            }
        }
        return party
    }

    /** The details' action button: Disband (leader), Leave (member), Withdraw (applicant) or Apply. */
    private fun ProtectedAccess.action(party: TobParty): TobParty? {
        val me = player.username
        when (roleIn(party)) {
            ROLE_LEADER -> {
                dismiss(me)
                for (name in parties.disband(party)) {
                    val member = online(name) ?: continue
                    showParty(member)
                    if (member !== player) member.mes("${player.displayName} has disbanded the party.")
                }
                mes("You disband your party.")
                return null
            }
            ROLE_MEMBER -> {
                leave(player)
                mes("You leave the party.")
                return null
            }
            ROLE_APPLICANT -> {
                party.applicants -= me
                mes("You withdraw your application.")
            }
            ROLE_ELSEWHERE -> mes("You're already in a party.")
            else ->
                when (parties.apply(party, me)) {
                    TobParties.Applied.Applied -> {
                        mes("You apply to join the party.")
                        online(party.leader)?.mes("${player.displayName} has applied to join your party.")
                    }
                    TobParties.Applied.Blocked -> mes("This party isn't taking applications from you.")
                    TobParties.Applied.Full -> mes("This party is full.")
                    TobParties.Applied.InAnotherParty -> mes("You're already in a party.")
                    TobParties.Applied.AlreadyIn -> Unit
                }
        }
        return party
    }

    private suspend fun ProtectedAccess.accept(party: TobParty, name: String) {
        if (name !in party.applicants) return
        val joined = online(name) ?: return mes("$name isn't online.").also { party.applicants -= name }
        if (!parties.join(party, name)) return mes("Your party is full.")
        chooseBotSeat(party, joined)
        showParty(joined)
        tell(party, "${joined.displayName} has joined the party.")
        followMode(party, joined)
        regear(party)
    }

    /** The newcomer takes a bot's seat: the leader picks which (when there's a choice). */
    private suspend fun ProtectedAccess.chooseBotSeat(party: TobParty, joined: Player) {
        val seats = party.group.seats
        val mine = seats.indexOfFirst { it.person == joined.username }
        val open = seats.indices.filter { it == mine || seats[it].person == null }
        if (open.size < 2) return
        val pick = menu("${joined.displayName} replaces which bot?", *open.map { "Player ${it + 1}: ${seats[it].role}" }.toTypedArray())
        val seat = open.getOrNull(pick) ?: return
        if (seat == mine) return
        val updated = seats.toMutableList()
        if (mine >= 0) updated[mine] = updated[mine].copy(person = null)
        updated[seat] = updated[seat].copy(person = joined.username)
        party.group = party.group.copy(seats = updated)
    }

    private fun ProtectedAccess.kick(party: TobParty, name: String) {
        if (!parties.kick(party, name)) return
        online(name)?.let {
            showParty(it)
            it.mes("You have been removed from ${player.displayName}'s party.")
        }
        tell(party, "${online(name)?.displayName ?: name} has been removed from the party.")
        regear(party)
    }

    private fun ProtectedAccess.script(name: String, vararg args: Any) = runClientScript(name.asRSCM(RSCMType.CLIENTSCRIPT), *args)

    private fun modeName(party: TobParty): String = if (online(party.leader)?.let(raids::isEntry) == true) "Entry" else "Normal"

    /** The list's Make party / My party button follows [tob_mycontroller]: -1 when you're not in a party. */
    private fun showParty(player: Player) {
        VarPlayerIntMapSetter.set(player, "varp.tob_mycontroller", if (parties.inParty(player.username)) 0 else -1)
    }

    /** A party plays its leader's mode: [joined] takes it up. */
    private fun followMode(party: TobParty, joined: Player) {
        val leader = online(party.leader) ?: return
        val entry = raids.isEntry(leader)
        if (raids.isEntry(joined) == entry) return
        raids.setEntry(joined, entry)
        joined.mes("You're on ${leader.displayName}'s mode: ${if (entry) "Entry" else "Normal"}.")
    }

    /** Takes [player] out of their party, sending their followers home if they led it; false if they weren't in one. */
    private fun leave(player: Player): Boolean {
        dismiss(player.username)
        val party = parties.leave(player.username) ?: return false
        showParty(player)
        tell(party, "${player.displayName} has left the party.")
        regear(party)
        return true
    }

    /** Gear up: the team's bot seats spawn by the leader in their kit and fall in behind them (replacing any already out). */
    private fun gearUp(party: TobParty, leader: Player): String? {
        val spawn = raids.gearUp ?: return "Not available yet."
        dismiss(party.leader)
        if (party.group.bots.isEmpty()) return "Everyone's a person: there are no bots to gear up."
        val line = spawn(party.group, leader.coords) ?: return "There's no room for the bots right now."
        raids.followers[party.leader] = line
        return null
    }

    /** After the team changes, the bots following its leader are swapped for the new team's. */
    private fun regear(party: TobParty) {
        if (party.leader !in raids.followers) return
        val leader = online(party.leader) ?: return dismiss(party.leader)
        gearUp(party, leader)?.let { leader.mes(it) }
    }

    private fun dismiss(leader: String) {
        for (bot in raids.followers.remove(leader) ?: return) raids.bots?.remove(bot)
    }

    private fun tell(party: TobParty, text: String) {
        for (name in party.members) online(name)?.mes(text)
    }

    /** Build Team: the leader sets the team up; anyone in the party can pick their own seat. */
    private suspend fun ProtectedAccess.buildTeam() {
        val party = parties[player.username] ?: parties.own(player.username)
        val leads = party.leader == player.username
        while (true) {
            val options = buildList {
                add("Show the team")
                add("Choose my seat")
                if (leads) add("Team size: ${party.group.size}")
                if (leads) add(if (raids.isEntry(player)) "Mode: Entry (switch to Normal)" else "Mode: Normal (switch to Entry)")
                if (leads) add("Freezers' spellbook")
                if (leads) add("Team setups")
                if (leads) add("Gear up the team")
                add("Done")
            }
            val picked = options[menu("Build Team", *options.toTypedArray())]
            when {
                picked == "Show the team" -> describe(party.group).forEach { mes(it) }
                picked == "Choose my seat" -> chooseSeat(party)
                picked.startsWith("Team size") -> chooseSize(party)
                picked.startsWith("Mode:") -> raids.switchMode(player)
                picked == "Freezers' spellbook" -> chooseBook(party)
                picked == "Team setups" -> teamSetups(party)
                picked == "Gear up the team" -> return gearUp(party, player)?.let { mes(it) } ?: mes("Your team falls in behind you.")
                else -> return
            }
        }
    }

    private suspend fun ProtectedAccess.chooseSize(party: TobParty) {
        val sizes = (maxOf(party.members.size, TobGroup.MIN_SIZE)..TobGroup.MAX_SIZE).toList()
        val choice = menu("Team size", *sizes.map { SIZE_NAMES.getValue(it) }.toTypedArray())
        val size = sizes[choice]
        val old = party.group.seats
        party.group = party.group.copy(seats = TobGroup.standardRoles(size).mapIndexed { i, role -> TobSeat(role, old.getOrNull(i)?.person) })
        party.reseat()
        party.teamSetup = null
        regear(party)
        mes("The team is a ${SIZE_NAMES.getValue(size)}.")
    }

    private suspend fun ProtectedAccess.chooseSeat(party: TobParty) {
        val seats = party.group.seats
        val choice = menu("Your seat", *seats.mapIndexed { i, s -> "Player ${i + 1}: ${s.role} (${s.person ?: "bot"})" }.toTypedArray())
        val target = seats[choice]
        if (target.person != null && target.person != player.username) return mes("${target.person} sits there.")
        val mine = seats.indexOfFirst { it.person == player.username }
        val updated = seats.toMutableList()
        if (mine >= 0) updated[mine] = updated[mine].copy(person = null)
        updated[choice] = target.copy(person = player.username)
        party.group = party.group.copy(seats = updated)
        regear(party)
        mes("You'll play Player ${choice + 1}, the ${target.role}.")
    }

    private suspend fun ProtectedAccess.chooseBook(party: TobParty) {
        val choice = menu("Freezers' spellbook", "Ancients (no Death Charge)", "Lunars with Spellbook Swap (Death Charge too)")
        val book = if (choice == 0) SeatBook.Standard else SeatBook.LunarSwap
        party.group = party.group.copy(seats = party.group.seats.map { if (it.role.freezes) it.copy(book = book) else it })
        regear(party)
        mes("Freezers on ${if (book == SeatBook.Standard) "the Ancients" else "the Lunars, swapping for barrages"}.")
    }

    /**
     * The leader's saved teams for the party's size ([TeamSetups.PER_SCALE] of them): load one (roles, the freezers'
     * book, the practice settings, and the seats' gear for Load Set at the gear rack), save the team as it stands over
     * one, or delete one.
     */
    private suspend fun ProtectedAccess.teamSetups(party: TobParty) {
        val size = party.group.size
        if (size < TeamSetups.MIN_SIZE) return mes("Team setups are for a duo up to a five: set the team size first.")
        val scale = SIZE_NAMES.getValue(size)
        while (true) {
            val slots = (0 until TeamSetups.PER_SCALE).map { TeamSetups.get(player, TeamSetups.index(size, it)) }
            val lines = slots.mapIndexed { i, team -> "${scale.replaceFirstChar(Char::titlecase)} team ${i + 1}: ${team?.let(::summary) ?: "empty"}" }
            val pick = menu("Team setups: $scale", *(lines + "Done").toTypedArray())
            if (pick >= slots.size) return
            val index = TeamSetups.index(size, pick)
            val team = slots[pick]
            if (team == null) {
                TeamSetups.save(player, index, capture(party))
                mes("Saved the team as $scale team ${pick + 1}: its roles, settings and everyone's gear.")
                continue
            }
            when (menu("$scale team ${pick + 1}", "Load it", "Save the team over it", "Delete it", "Back")) {
                0 -> return loadTeam(party, team)
                1 -> {
                    TeamSetups.save(player, index, capture(party))
                    mes("$scale team ${pick + 1} now holds the team as it stands.")
                }
                2 -> {
                    TeamSetups.delete(player, index)
                    mes("$scale team ${pick + 1} deleted.")
                }
            }
        }
    }

    private fun summary(team: TeamSetup): String = team.seats.joinToString(", ") { it.role.name }

    /** The team as it stands: each seat's role and book, and the gear of whoever fills it (person or following bot). */
    private fun capture(party: TobParty): TeamSetup {
        val following = ArrayDeque(raids.followers[party.leader].orEmpty())
        val seats =
            party.group.seats.map { seat ->
                val wearer = if (seat.person != null) online(seat.person) else following.removeFirstOrNull()
                TeamSeat(seat.role, seat.book, wearer?.let { GearSetup.capture(it, spellbooks.activeSpellbook(it)) })
            }
        return TeamSetup(seats, party.group.settings)
    }

    private fun ProtectedAccess.loadTeam(party: TobParty, team: TeamSetup) {
        if (party.members.size > team.size) return mes("Your party has more people than that team has seats.")
        val old = party.group.seats
        party.group = party.group.copy(seats = team.seats.mapIndexed { i, s -> TobSeat(s.role, old.getOrNull(i)?.person, s.book) }, settings = team.settings)
        party.reseat()
        party.teamSetup = team
        regear(party)
        tell(party, "${player.displayName} loads a team setup: ${summary(team)}. Load Set from any seat at the gear rack.")
    }

    companion object {
        private const val LIST = "tob_partylist:list"
        private const val CONTENTS = "tob_partylist:contents"
        private const val UNIVERSE = "tob_partydetails:universe"
        private const val LIST_LINES = 45
        private const val LIST_MY_PARTY = 1
        private const val LIST_FILTER = 2
        private const val ADD_LINE = "clientscript.[clientscript,tob_partylist_addline]"
        private val EMPTY_ROW = List(10) { "" }.joinToString("|")
        private const val ADD_MEMBER = "clientscript.[clientscript,tob_partydetails_addmember]"
        private const val ADD_APPLICANT = "clientscript.[clientscript,tob_partydetails_addapplicant]"
        // tob_partydetails_finalise in osrs-dumps; the cache's names table leaves it unnamed
        private const val FINALISE = "clientscript.[clientscript,script2323]"

        // tob_partydetails:universe's pause buttons (enum_1939, then the member, accept and reject rows)
        private const val DETAILS_BACK = 0
        private const val DETAILS_REFRESH = 1
        private const val DETAILS_UNBLOCK = 2
        private const val DETAILS_SIZE = 3
        private const val DETAILS_LEVEL = 4
        private const val DETAILS_ACTION = 5
        private const val DETAILS_MODE = 6
        private const val KICK = 7
        private const val MAX_APPLICANTS = 10
        private const val MAX_SPECTATE = 8
        private const val ACCEPT = KICK + 5
        private const val REJECT = ACCEPT + MAX_APPLICANTS
        private const val DETAILS_SUBS = REJECT + MAX_APPLICANTS

        private const val ROLE_MAY_APPLY = 0
        private const val ROLE_MEMBER = 1
        private const val ROLE_LEADER = 2
        private const val ROLE_APPLICANT = 3
        private const val ROLE_ELSEWHERE = 4
        private const val MODE_NORMAL = 0
        private const val MODE_ENTRY = 1
        private const val MAX_COMBAT = 126

        val SIZE_NAMES = mapOf(1 to "solo", 2 to "duo", 3 to "trio", 4 to "four", 5 to "five")

        fun describe(group: TobGroup): List<String> =
            group.seats.mapIndexed { i, s ->
                val book = if (s.role.freezes && s.book == SeatBook.LunarSwap) ", Lunars" else ""
                "Player ${i + 1}: ${s.role}$book - ${s.person ?: "bot"}"
            }
    }
}
