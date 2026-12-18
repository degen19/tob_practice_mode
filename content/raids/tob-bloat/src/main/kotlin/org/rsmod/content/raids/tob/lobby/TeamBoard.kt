@file:OptIn(dev.openrune.types.util.UncheckedType::class)

package org.rsmod.content.raids.tob.lobby

import dev.openrune.ServerCacheManager
import dev.openrune.definition.type.widget.IfEvent
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.types.aconverted.interf.IfButtonOp
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.rsmod.api.combat.commons.magic.Spellbook
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.output.runClientScript
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stopInvTransmit
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.api.spells.autocast.MagicSpellbookManager
import org.rsmod.content.raids.tob.solo.NyloRole
import org.rsmod.content.raids.tob.solo.PlanMove
import org.rsmod.content.raids.tob.solo.PlanRoom
import org.rsmod.content.raids.tob.solo.PlanSchema
import org.rsmod.content.raids.tob.solo.RoomPlan
import org.rsmod.content.raids.tob.solo.SeatBook
import org.rsmod.content.raids.tob.solo.SeatPlan
import org.rsmod.content.raids.tob.solo.SoloRaids
import org.rsmod.content.raids.tob.solo.TobGroup
import org.rsmod.content.raids.tob.solo.TobPlans
import org.rsmod.content.raids.tob.solo.TobRoom
import org.rsmod.content.raids.tob.solo.TobSeat
import org.rsmod.content.skills.magic.runepouch.RunePouch
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.PlayerList
import org.rsmod.game.inv.InvObj
import org.rsmod.game.inv.Inventory

/** The bots' own kit for a seat in a room, set by the bot module (none on the player-only build). */
object TeamBoardHooks {
    @Volatile var kit: (room: TobRoom, size: Int, seat: Int, role: NyloRole, book: SeatBook) -> GearSetup? = { _, _, _, _, _ -> null }

    /** The bots' own procedure for a room, as a plan seat by seat (null: none to show), so Build Procedure starts from it. */
    @Volatile var defaultPlan: (room: PlanRoom, roles: List<NyloRole>) -> RoomPlan? = { _, _ -> null }
}

/**
 * Mr. Mordaut's team screens, laid out as the team builder canvas and filling the client: Build Team (the party
 * board: quick list, a column a player, team totals), Saved Teams (the team library), Build Procedure (a panel a seat,
 * each phase's attacks), Saved Procedures (a library a room) and Assign Roles (a card a seat in orb order).
 *
 * Each screen is a [View] built from the party and the player's screen state: what the draw scripts are sent and what
 * a click does both come from it, so a click always lands on what was drawn.
 */
@Singleton
class TeamBoard
@Inject
constructor(
    private val parties: TobParties,
    private val players: PlayerList,
    private val raids: SoloRaids,
    private val spellbooks: MagicSpellbookManager,
) {
    enum class Screen(val title: String, val side: Boolean = false) {
        None(""),
        BuildTeam("Build Team", side = true),
        SavedTeams("Team Library"),
        BuildProcedure("Build Procedure"),
        SavedProcedures("Saved Procedures"),
        Roles("Assign Roles"),
    }

    /** Screen state, one temp varp: screen, tab, a selection (quick item, library row or person), the attack picker and a pending confirm. */
    private class State(val screen: Screen, val tab: Int, val sel: Int, val pick: Int, val confirm: Int)

    private fun state(player: Player): State {
        val v = player.vars[STATE]
        return State(Screen.entries.getOrElse(SetupBits.get(v, 0, 3)) { Screen.None }, SetupBits.get(v, 3, 4), SetupBits.get(v, 7, 8) - 1, SetupBits.get(v, 15, 7), SetupBits.get(v, 22, 6))
    }

    private fun setState(player: Player, s: State) {
        var v = SetupBits.set(0, 0, 3, s.screen.ordinal)
        v = SetupBits.set(v, 3, 4, s.tab)
        v = SetupBits.set(v, 7, 8, (s.sel + 1).coerceIn(0, 255))
        v = SetupBits.set(v, 15, 7, s.pick)
        v = SetupBits.set(v, 22, 6, s.confirm)
        VarPlayerIntMapSetter.set(player, STATE, v)
    }

    private fun update(player: Player, change: (State) -> State) = setState(player, change(state(player)))

    private fun online(name: String): Player? = players.firstOrNull { it.username.equals(name, ignoreCase = true) }

    private fun party(player: Player): TobParty = parties[player.username] ?: parties.own(player.username)

    private fun boardInv(player: Player): Inventory = player.invMap.getOrPut(BOARD_INV)

    /**
     * One thing on a bar of the window (the header, the tab row or the foot): a stone button, plain text, clickable
     * text or a search field, at the left or packed to the right; [press] gets the op (1 or 2).
     */
    private class Item(
        val label: String,
        val colour: Int = ORANGE,
        val type: Int = STONE,
        val right: Boolean = false,
        val on: Boolean = false,
        val op: String = label,
        val press: (suspend (op: Int) -> Unit)? = null,
    ) {
        fun code(): String = "$type`$colour`${if (on) TAB_ON else STONE_BG}`${if (right) 1 else 0}`${if (press != null) op.replace("`", "'").replace("~", "-") else ""}`${label.replace("`", "'").replace("~", "-")}"
    }

    private fun stone(label: String, colour: Int = ORANGE, right: Boolean = false, on: Boolean = false, press: (suspend (op: Int) -> Unit)? = null) =
        Item(label, if (on) YELLOW else colour, STONE, right, on, label, press)

    private fun text(label: String, colour: Int = ORANGE, right: Boolean = false) = Item(label, colour, TEXT, right)

    /** What a screen draws, and its clicks by layer: main, side and overlay get the subcomponent and op. */
    private class View(
        val header: List<Item> = emptyList(),
        val tabs: List<Item> = emptyList(),
        val footer: List<Item> = emptyList(),
        val draw: () -> Unit = {},
        val main: suspend (sub: Int, op: Int) -> Unit = { _, _ -> },
        val side: suspend (sub: Int, op: Int) -> Unit = { _, _ -> },
        val overlay: suspend (sub: Int, op: Int) -> Unit = { _, _ -> },
        val drag: suspend (from: String, fromSub: Int, to: String, toSub: Int) -> Unit = { _, _, _, _ -> },
    )

    /* ---- opening, drawing and clicks */

    fun open(access: ProtectedAccess, screen: Screen, tab: Int = -1) {
        val player = access.player
        val party = party(player)
        access.ifOpenMainModal(BOARD_IF, colour = -1, transparency = FULL_MODAL)
        // after the open: reopening to switch screens closes the old one first, and its close clears the state
        val first =
            when {
                tab >= 0 -> tab
                else -> 0
            }
        val tabs = when (screen) { Screen.BuildTeam -> GEAR_STAGES; Screen.SavedTeams -> TEAM_TABS.size; Screen.BuildProcedure, Screen.SavedProcedures -> PlanRoom.entries.size; else -> 1 }
        setState(player, State(screen, first.coerceIn(0, tabs - 1), -1, 0, 0))
        access.ifSetEvents(HEADER, 0 until BAR_SUBS, IfEvent.Op1, IfEvent.Op2)
        access.ifSetEvents(TABS, 0 until BAR_SUBS, IfEvent.Op1)
        access.ifSetEvents(FOOTER, 0 until BAR_SUBS, IfEvent.Op1, IfEvent.Op2)
        // only the items themselves drag: with the panels under them draggable too, the client picked up the panel (12/9)
        access.ifSetEvents(SIDE, 0 until QUICK_IDS, IfEvent.Op1, IfEvent.Op2, IfEvent.Op3, IfEvent.Op4, IfEvent.Op5, IfEvent.Op6, IfEvent.DragTarget)
        access.ifSetEvents(SIDE, QUICK_IDS until SIDE_SUBS, IfEvent.Op1, IfEvent.Op2, IfEvent.Op3, IfEvent.Op4, IfEvent.Op5, IfEvent.Op6, IfEvent.Depth2, IfEvent.DragTarget)
        access.ifSetEvents(SIDE, SIDE_SUBS until SIDE_SUBS + SIDE_EXTRA, IfEvent.Op1, IfEvent.Op2, IfEvent.DragTarget)
        access.ifSetEvents(MAIN, 0 until MAIN_SUBS, IfEvent.Op1, IfEvent.Op2, IfEvent.Op3, IfEvent.Op4, IfEvent.Op5, IfEvent.Op6, IfEvent.Op7, IfEvent.DragTarget)
        if (screen == Screen.BuildTeam) {
            for (k in 0 until TobGroup.MAX_SIZE) {
                val items = k * SEAT_IDS + ITEM_IDS
                access.ifSetEvents(MAIN, items until items + SEAT_SLOTS, IfEvent.Op1, IfEvent.Op2, IfEvent.Op3, IfEvent.Op4, IfEvent.Op5, IfEvent.Op6, IfEvent.Op7, IfEvent.Depth2, IfEvent.DragTarget)
            }
        }
        access.ifSetEvents(OVERLAY, 0 until OVERLAY_SUBS, IfEvent.Op1)
        access.ifSetEvents(SPLIT, 0..0, IfEvent.Depth1)
        access.runClientScript(OPEN.asRSCM(RSCMType.CLIENTSCRIPT), if (screen.side) 1 else 0, title(party, screen))
        access.invTransmit(boardInv(player))
        draw(access)
        opened(player)
    }

    /** Set by [TobPartyScript]: a refit a tick after opening. */
    var opened: (Player) -> Unit = {}

    private fun title(party: TobParty, screen: Screen): String {
        val name = working(party).name.ifEmpty { "New team" }
        return when (screen) {
            Screen.BuildTeam -> name
            Screen.Roles -> "Seats: $name"
            Screen.BuildProcedure -> "Procedure: $name"
            else -> screen.title
        }
    }

    /** The window changed size (or the modal had yet to settle on opening): the frame and the screen laid out again. */
    fun refit(access: ProtectedAccess) {
        val player = access.player
        val s = state(player)
        if (s.screen == Screen.None || !player.ui.containsModal(BOARD_IF)) return
        access.runClientScript(OPEN.asRSCM(RSCMType.CLIENTSCRIPT), if (s.screen.side) 1 else 0, title(party(player), s.screen))
        draw(access)
    }

    fun closed(player: Player) {
        if (state(player).screen != Screen.BuildTeam) previews.remove(player.username)   // closing mid-preview keeps what's loaded
        boardInv(player).fillNulls()
        player.stopInvTransmit(boardInv(player))
        setState(player, State(Screen.None, 0, -1, 0, 0))
    }

    private fun view(access: ProtectedAccess): View? {
        val s = state(access.player)
        val party = party(access.player)
        return when (s.screen) {
            Screen.BuildTeam -> buildTeam(access, s, party)
            Screen.SavedTeams -> savedTeams(access, s, party)
            Screen.BuildProcedure -> buildProcedure(access, s, party)
            Screen.SavedProcedures -> savedProcedures(access, s, party)
            Screen.Roles -> roles(access, s, party)
            Screen.None -> null
        }
    }

    private fun draw(access: ProtectedAccess) {
        val v = view(access) ?: return
        for ((layer, items) in listOf(HEADER to v.header, TABS to v.tabs, FOOTER to v.footer)) {
            access.runClientScript(BAR.asRSCM(RSCMType.CLIENTSCRIPT), layer.asRSCM(RSCMType.COMPONENT), items.joinToString("~") { it.code() })
        }
        v.draw()
    }

    /** Every click on the window: [layer] is the static layer it landed on. */
    suspend fun click(access: ProtectedAccess, layer: String, sub: Int, op: IfButtonOp) {
        val player = access.player
        val before = state(player)
        val v = view(access) ?: return
        val party = party(player)
        val leaderOnly = before.screen != Screen.Roles && layer != TABS
        if (leaderOnly && party.leader != player.username) {
            access.mes("Only the party leader can change the team and its plans.")
            return
        }
        when (layer) {
            HEADER -> v.header.getOrNull(sub / ITEM_IDS_STEP)?.press?.invoke(op.slot)
            FOOTER -> v.footer.getOrNull(sub / ITEM_IDS_STEP)?.press?.invoke(op.slot)
            TABS -> v.tabs.getOrNull(sub / ITEM_IDS_STEP)?.press?.invoke(op.slot)
            MAIN -> v.main(sub, op.slot)
            SIDE -> v.side(sub, op.slot)
            OVERLAY -> v.overlay(sub, op.slot)
        }
        val after = state(player)
        if (after.screen == before.screen && after.screen != Screen.None && player.ui.containsModal(BOARD_IF)) draw(access)
    }

    /** Tests: presses the bar item (header, tab row or foot) whose label starts with [label]; false when there's none. */
    suspend fun press(access: ProtectedAccess, layer: String, label: String, op: IfButtonOp = IfButtonOp.Op1): Boolean {
        val v = view(access) ?: return false
        val items = when (layer) { HEADER -> v.header; TABS -> v.tabs; FOOTER -> v.footer; else -> return false }
        val i = items.indexOfFirst { it.press != null && it.label.startsWith(label) }
        if (i < 0) return false
        click(access, layer, i * ITEM_IDS_STEP + 4, op)
        return true
    }

    /** A drag on the window, from [from]'s [fromSub] onto [to]'s [toSub] (Build Team: quick list and player slots). */
    suspend fun drag(access: ProtectedAccess, from: String, fromSub: Int, to: String, toSub: Int) {
        val player = access.player
        val before = state(player)
        val v = view(access) ?: return
        if (party(player).leader != player.username) return access.mes("Only the party leader can change the team and its plans.")
        v.drag(from, fromSub, to, toSub)
        if (state(player).screen == before.screen && player.ui.containsModal(BOARD_IF)) draw(access)
    }

    private fun confirming(s: State, action: Int, slot: Int): Boolean = s.confirm == action * 8 + slot + 1

    private fun confirm(player: Player, action: Int, slot: Int) = update(player) { State(it.screen, it.tab, it.sel, it.pick, action * 8 + slot + 1) }

    private fun clearConfirm(player: Player) = update(player) { State(it.screen, it.tab, it.sel, it.pick, 0) }

    private fun icon(obj: String): Int = obj.asRSCM(RSCMType.OBJ)

    /* ---- Build Team: the party board */

    /** The room whose walk-in a Build Team tab edits: going into a room, or coming out of the one before it. */
    private fun gearTab(tab: Int): TobRoom? =
        when {
            tab == 0 -> null
            tab < COMING_OUT -> TobRoom.entries.getOrNull(tab - 1)
            else -> TobRoom.entries.getOrNull(tab - COMING_OUT + 1)
        }

    /** The room tab (1 to 6) a stage sits under; 0 for Entry. */
    private fun stageRoom(tab: Int): Int = if (tab < COMING_OUT) tab else tab - COMING_OUT + 1

    private fun stageWhere(tab: Int): String {
        val name = GEAR_TABS[stageRoom(tab)]
        return if (tab < COMING_OUT) "going into $name" else "coming out of $name"
    }

    private fun roomName(room: TobRoom): String = GEAR_TABS[room.ordinal + 1]

    /** Where a stage's floor is: coming out of the room before [room] is still that room. */
    private fun floorName(room: TobRoom): String = TobRoom.entries.getOrNull(room.ordinal - 1)?.let { roomName(it) } ?: roomName(room)

    /**
     * What was dropped going into the room before [room] and is still there when the team comes out of it: each drop
     * not yet matched by a pick-up planned on [room]'s walk-in. A drop's [TeamMove.from] is who dropped it.
     */
    private fun leftOnFloor(plan: TeamSetup, room: TobRoom): List<TeamMove> {
        val before = TobRoom.entries.getOrNull(room.ordinal - 1) ?: return emptyList()
        val picked = plan.moves.filter { it.room == room && it.from == TeamMove.DROP }.toMutableList()
        return plan.moves.filter { it.room == before && it.to == TeamMove.DROP }.filter { d ->
            val p = picked.firstOrNull { it.obj == d.obj && it.count == d.count }
            if (p != null) picked.remove(p)
            p == null
        }
    }

    private fun stageTitle(tab: Int): String = stageWhere(tab).replaceFirstChar(Char::titlecase)

    private fun isBot(seat: TobSeat): Boolean = seat.person == null

    private fun stackable(obj: Int): Boolean = ServerCacheManager.getItem(obj)?.stackable == true

    private fun wearpos(obj: Int): Int = ServerCacheManager.getItem(obj)?.wearpos1 ?: -1

    private fun bookName(book: Spellbook): String = when (book) { Spellbook.Standard -> "Standard"; Spellbook.Ancients -> "Ancients"; Spellbook.Lunars -> "Lunars"; Spellbook.Arceuus -> "Arceuus" }

    private fun quickItems(): List<Pair<String, List<Int>>> = quickLists()

    /** Seat [k]'s gear on [room]'s tab, as it stands (planned, carried over, or the bots' kit), editable from here. */
    private fun seatGear(plan: TeamSetup, party: TobParty, k: Int, room: TobRoom?): GearSetup =
        gearAt(plan, party, k, room).first ?: GearSetup(List(GearSetup.WORN) { null }, List(GearSetup.PACK) { null }, Spellbook.Standard)

    /** Puts [gear] as seat [k]'s for the tab: the lobby's (its saved gear) or a room's plan. */
    private fun setGear(party: TobParty, plan: TeamSetup, k: Int, room: TobRoom?, gear: GearSetup) {
        party.teamSetup = if (room == null) plan.copy(seats = plan.seats.mapIndexed { i, t -> if (i == k) t.copy(gear = gear) else t }) else plan.withRoomGear(room, k, gear)
    }

    private fun with(gear: GearSetup, slot: Int, obj: InvObj?): GearSetup =
        if (slot < GearSetup.WORN) gear.copy(worn = gear.worn.mapIndexed { i, o -> if (i == slot) obj else o })
        else gear.copy(pack = gear.pack.mapIndexed { i, o -> if (i == slot - GearSetup.WORN) obj else o })

    private fun at(gear: GearSetup, slot: Int): InvObj? = if (slot < GearSetup.WORN) gear.worn.getOrNull(slot) else gear.pack.getOrNull(slot - GearSetup.WORN)

    /** [item] onto [gear]: its worn slot when that's free, else the first free pack slot; null when there's no room. */
    private fun add(gear: GearSetup, item: InvObj): GearSetup? {
        val pos = wearpos(item.id)
        if (pos in 0 until GearSetup.WORN && gear.worn[pos] == null) return with(gear, pos, item)
        if (stackable(item.id)) gear.pack.indexOfFirst { it?.id == item.id }.takeIf { it >= 0 }?.let { i -> return with(gear, GearSetup.WORN + i, InvObj(item.id, (gear.pack[i]!!.count.toLong() + item.count).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())) }
        val free = gear.pack.indexOfFirst { it == null }
        return if (free < 0) null else with(gear, GearSetup.WORN + free, item)
    }

    /** Tests: how many of a stackable to place, without the count dialog. */
    @Volatile var testAmount: Int? = null

    /** Tests: the text typed for a name or description. */
    @Volatile var testString: String? = null

    private suspend fun amount(access: ProtectedAccess, obj: Int): Int = if (stackable(obj)) testAmount ?: access.countDialog("How many?").coerceAtLeast(0) else 1

    private fun buildTeam(access: ProtectedAccess, s: State, party: TobParty): View {
        val player = access.player
        val plan = working(party)
        val room = gearTab(s.tab)
        val size = party.group.size
        val seats = party.group.seats
        val gears = (0 until size).map { seatGear(plan, party, it, room) }
        val pouches = (0 until size).map { pouchAt(plan, party, it, room) }
        val query = itemSearches[player.username].orEmpty()
        val quick = if (query.isNotEmpty()) listOf("Search: $query" to searchItems(query)) else quickItems()
        val flat = quick.flatMap { it.second }
        val selected = flat.getOrNull(s.sel)
        val inv = boardInv(player)

        fun slotObj(k: Int, slot: Int): InvObj? = if (slot >= POUCH_AT) pouches[k].getOrNull(slot - POUCH_AT) else at(gears[k], slot)

        /** Puts [obj] in seat [k]'s [slot] (or empties it): worn, pack or rune pouch. False (with why) when it can't go there. */
        fun setSlot(k: Int, slot: Int, obj: InvObj?): Boolean {
            val current = working(party)
            if (slot >= POUCH_AT) {
                if (obj != null && !RunePouch.isRune(dev.openrune.rscm.RSCM.getReverseMapping(RSCMType.OBJ, obj.id))) {
                    access.mes("Only runes go in the rune pouch.")
                    return false
                }
                val list = pouchAt(current, party, k, room).toMutableList()
                list[slot - POUCH_AT] = obj
                party.teamSetup = current.withPouch(TeamSetup.pouchKey(room), k, list)
                return true
            }
            if (obj != null && slot < GearSetup.WORN && wearpos(obj.id) != slot) {
                access.mes("${ServerCacheManager.getItem(obj.id)?.name ?: "That"} isn't worn there.")
                return false
            }
            setGear(party, current, k, room, with(seatGear(current, party, k, room), slot, obj))
            return true
        }

        suspend fun place(obj: Int, k: Int, slot: Int) {
            val n = amount(access, obj)
            if (n > 0) setSlot(k, slot, InvObj(obj, n))
        }

        val moves = if (room == null) emptyList() else plan.moves.filter { it.room == room }
        val drops = moves.filter { it.to == TeamMove.DROP }
        val trades = moves.filter { it.to != TeamMove.DROP }.take(LOG_ROWS)
        val leftovers = if (room == null) emptyList() else leftOnFloor(plan, room)
        val floor = (drops.map { InvObj(it.obj, it.count) } + leftovers.map { InvObj(it.obj, it.count) }).take(FLOOR_MAX)
        fun objName(obj: Int): String = ServerCacheManager.getItem(obj)?.name ?: "item"
        fun many(m: TeamMove): String = if (m.count > 1) "${m.count} x ${objName(m.obj)}" else objName(m.obj)
        val draw = {
            inv.fillNulls()
            for (k in 0 until size) {
                val g = gears[k]
                for (i in 0 until GearSetup.WORN) inv[k * SEAT_SLOTS + i] = g.worn[i]
                for (i in 0 until GearSetup.PACK) inv[k * SEAT_SLOTS + GearSetup.WORN + i] = g.pack[i]
                for (i in 0 until POUCH) inv[k * SEAT_SLOTS + POUCH_AT + i] = pouches[k].getOrNull(i)
            }
            if (room == null) {
                for ((i, obj) in flat.take(TOTALS_AT - QUICK_AT).withIndex()) inv[QUICK_AT + i] = InvObj(obj, 1)
            } else {
                for ((i, o) in floor.withIndex()) inv[QUICK_AT + i] = o
                for ((i, m) in trades.withIndex()) inv[LOG_AT + i] = InvObj(m.obj, m.count)
                for (k in 0 until size) for ((i, m) in moves.filter { it.from == k }.take(LOST_MAX).withIndex()) inv[LOST_AT + k * LOST_STRIDE + i] = InvObj(m.obj, m.count)
            }
            val totals = LinkedHashMap<Int, Long>()
            for (k in 0 until size) for (o in gears[k].worn + gears[k].pack + pouches[k]) if (o != null) totals[o.id] = (totals[o.id] ?: 0L) + o.count
            for ((i, e) in totals.entries.take(TOTALS).withIndex()) inv[TOTALS_AT + i] = InvObj(e.key, e.value.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            val cols =
                (0 until size).joinToString("|") { k ->
                    val seat = seats[k]
                    val lost = if (room == null) emptyList() else moves.filter { it.from == k }
                    val gained = if (room == null) "" else moves.filter { it.to == k }.mapNotNull { m -> (0 until SEAT_SLOTS).firstOrNull { slotObj(k, it)?.id == m.obj } }.joinToString(",", ",", ",")
                    val canRemove = isBot(seat) && size > 1 && size > party.members.size
                    val lostLabel = if (lost.isEmpty()) "" else if (lost.size == 1) "Hands over 1 item" else "Hands over ${lost.size} items"
                    "${if (isBot(seat)) "BOT" else "PLAYER"};Player ${k + 1};${gears[k].book.ordinal};${if (canRemove) 1 else 0};${lost.size.coerceAtMost(LOST_MAX)};$lostLabel;${bookName(gears[k].book)};$gained"
                }
            val left =
                if (room == null) ""
                else {
                    val log = trades.joinToString("~") { m -> (if (m.from == TeamMove.DROP) "Player ${m.to + 1} picks up ${many(m)}" else "Player ${m.from + 1} gives Player ${m.to + 1} ${many(m)}") + "``${0x1f1a14}" }
                    val ops = (drops.map { "Pick back up" } + leftovers.map { m -> (listOf(m.from) + (0 until size).filter { it != m.from }).joinToString(";") { "Player ${it + 1} picks up" } }).take(FLOOR_MAX)
                    listOf(
                        stageTitle(s.tab),
                        "On the floor in ${floorName(room)}",
                        floor.size.toString(),
                        "",
                        "Drag an item onto another player to trade it to them before ${roomName(room)}; dropping it on a filled slot swaps the two. Right-click an item to drop it on the floor here; what was left on the floor in the room before can be picked up. The bots make these trades themselves.",
                        log,
                        ops.joinToString("~"),
                    ).joinToString("^")
                }
            access.runClientScript(PARTY.asRSCM(RSCMType.CLIENTSCRIPT), size, cols, quick.joinToString("|") { (cat, items) -> "${clean(cat)};${items.size}" }, if (selected != null) s.sel else -1, if (room != null) 1 else 0, left, clean(query))
            access.runClientScript(TOTALS_SCRIPT.asRSCM(RSCMType.CLIENTSCRIPT), minOf(totals.size, TOTALS))
        }

        /** Seat [k]'s [slot] item to seat [to]: moved in the lobby (onto [toSlot] if given), a planned trade before a room. */
        suspend fun hand(k: Int, slot: Int, to: Int, toSlot: Int?) {
            val whole = slotObj(k, slot) ?: return
            if (to !in 0 until size) return
            val part = to != k && whole.count > 1 && stackable(whole.id)
            val item = if (!part) whole else InvObj(whole.id, (testAmount ?: access.countDialog("How many?")).coerceIn(0, whole.count))
            if (item.count == 0) return
            val left = if (item.count < whole.count) InvObj(whole.id, whole.count - item.count) else null
            if (room != null && to != k) return plan(party, working(party), room, k, to, item)
            if (toSlot == null) {
                if (slot >= POUCH_AT) return
                val moved = add(gears[to], item) ?: return access.mes("Player ${to + 1} has no room for it.")
                if (setSlot(k, slot, left)) setGear(party, working(party), to, room, moved)
                return
            }
            if (to == k && toSlot == slot) return
            val there = slotObj(to, toSlot)
            if (left != null) {
                if (there != null && there.id != item.id) return access.mes("Part of a stack goes onto an empty slot or the same item.")
                val total = (there?.count ?: 0).toLong() + item.count
                if (total > Int.MAX_VALUE) return access.mes("That stack can't hold any more.")
                if (!setSlot(to, toSlot, InvObj(item.id, total.toInt()))) return
                if (!setSlot(k, slot, left)) setSlot(to, toSlot, there)
                return
            }
            if (!setSlot(to, toSlot, item)) return
            if (!setSlot(k, slot, there)) setSlot(to, toSlot, there)
        }

        val slotClick: suspend (Int, Int, Boolean, Int) -> Unit = slotClick@{ k, slot, hasItem, op ->
            val item = slotObj(k, slot)
            when {
                op == 1 && selected != null -> place(selected, k, slot)
                op == 1 && hasItem -> setSlot(k, slot, null)
                op in 2..6 && item != null -> hand(k, slot, op - 2, null)
                op == 7 && item != null && room != null -> plan(party, plan, room, k, TeamMove.DROP, item)
            }
        }
        fun count(stage: Int): Int = gearTab(stage)?.let { r -> plan.moves.count { it.room == r } } ?: 0
        val roomTabs =
            (0..TobRoom.entries.size).map { r ->
                val on = stageRoom(s.tab) == r
                val n = if (r == 0) 0 else count(r)
                stone(if (n > 0) "${GEAR_TABS[r]} ($n)" else GEAR_TABS[r], on = on) { update(player) { State(it.screen, r, -1, 0, 0) } }
            }
        val phaseTabs =
            if (s.tab == 0) emptyList()
            else {
                val r = stageRoom(s.tab)
                listOfNotNull(r, (r + COMING_OUT - 1).takeIf { r < TobRoom.entries.size }).mapIndexed { i, stage ->
                    val n = count(stage)
                    Item(if (i == 0) "Going in" + (if (n > 0) " ($n)" else "") else "Coming out" + (if (n > 0) " ($n)" else ""), WHITE, STONE, on = stage == s.tab) { update(player) { State(it.screen, stage, -1, 0, 0) } }
                }
            }
        return View(
            header =
                listOf(
                    text("Description:"),
                    Item(plan.desc.ifEmpty { "Click to add a description." }, WHITE, LINK, op = "Edit description") {
                        val desc = (testString ?: access.stringDialog("Description:")).trim().take(DESC_MAX)
                        party.teamSetup = working(party).copy(desc = desc)
                        open(access, Screen.BuildTeam, s.tab)
                    },
                ) +
                    (if (size < TobGroup.MAX_SIZE) listOf(stone("+ Add player ($size/${TobGroup.MAX_SIZE})", YELLOW, right = true) { resize(party, size + 1) }) else emptyList()) +
                    listOf(
                        stone("Rename", right = true) {
                            val name = (testString ?: access.stringDialog("Team name:")).trim().take(NAME_MAX)
                            if (name.isNotEmpty()) party.teamSetup = working(party).copy(name = name)
                            open(access, Screen.BuildTeam, s.tab)
                        },
                        stone("Copy setup", right = true) { exportCode(access, working(party)) },
                        stone("Save team", GREEN, right = true) { saveTeam(access, party, s.tab) },
                    ),
            tabs = roomTabs + phaseTabs + text(if (room == null) "What each player brings into the Theatre." else "Gear ${stageWhere(s.tab)}. Green = just received.", GREY),
            footer = previewFoot(access, party),
            draw = draw,
            side = side@{ sub, op ->
                if (room != null) {
                    val at = sub - QUICK_IDS
                    if (at in 0 until FLOOR_MAX) {
                        drops.getOrNull(at)?.let { party.teamSetup = working(party).copy(moves = working(party).moves - it) }
                        leftovers.getOrNull(at - drops.size)?.takeIf { at >= drops.size }?.let { m ->
                            val picker = (listOf(m.from) + (0 until size).filter { it != m.from }).getOrNull(op - 1) ?: return@side
                            val now = working(party)
                            if (now.moves.size < TeamSetups.MAX_MOVES) party.teamSetup = now.copy(moves = now.moves + TeamMove(room, TeamMove.DROP, picker, m.obj, m.count))
                        }
                    }
                    if (sub >= LOG_IDS && (sub - LOG_IDS) % LOG_STRIDE == LOG_UNDO) trades.getOrNull((sub - LOG_IDS) / LOG_STRIDE)?.let { party.teamSetup = working(party).copy(moves = working(party).moves - it) }
                    return@side
                }
                if (sub == SEARCH_ID) {
                    if (op == 2) itemSearches.remove(player.username)
                    else {
                        val typed = (testString ?: access.stringDialog("Search for an item:")).trim().take(NAME_MAX)
                        if (typed.isEmpty()) itemSearches.remove(player.username) else itemSearches[player.username] = typed
                    }
                    open(access, Screen.BuildTeam, s.tab)
                    return@side
                }
                val obj = flat.getOrNull(sub - QUICK_IDS) ?: return@side
                when (op) {
                    1 -> update(player) { State(it.screen, it.tab, if (it.sel == sub - QUICK_IDS) -1 else sub - QUICK_IDS, 0, 0) }
                    in 2..6 -> {
                        val k = op - 2
                        if (k in 0 until size) {
                            val n = amount(access, obj)
                            if (n > 0) setGear(party, plan, k, room, add(gears[k], InvObj(obj, n)) ?: return@side access.mes("Player ${k + 1} has no room for it."))
                        }
                    }
                }
            },
            main = { sub, op ->
                val k = sub / SEAT_IDS
                val local = sub % SEAT_IDS
                if (k in 0 until size) {
                    when (local) {
                        in WELL_IDS until WELL_IDS + SEAT_SLOTS -> slotClick(k, local - WELL_IDS, false, op)
                        in ITEM_IDS until ITEM_IDS + SEAT_SLOTS -> slotClick(k, local - ITEM_IDS, true, op)
                        in BOOK_IDS -> {
                            val g = gears[k]
                            val book = Spellbook.entries.getOrNull(op - 2) ?: Spellbook.entries[(g.book.ordinal + 1) % Spellbook.entries.size]
                            if (book != g.book) setGear(party, plan, k, room, g.copy(book = book))
                        }
                        in KIND_IDS -> open(access, Screen.Roles)
                        in REMOVE_IDS -> if (isBot(seats[k]) && size > party.members.size) removeSeat(party, k)
                    }
                }
            },
            drag = drag@{ from, fromSub, to, toSub ->
                fun seatSlot(sub: Int): Pair<Int, Int>? {
                    val k = sub / SEAT_IDS
                    val local = sub % SEAT_IDS
                    if (k !in 0 until size) return null
                    return when (local) {
                        in WELL_IDS until WELL_IDS + SEAT_SLOTS -> k to local - WELL_IDS
                        in ITEM_IDS until ITEM_IDS + SEAT_SLOTS -> k to local - ITEM_IDS
                        else -> null
                    }
                }
                when {
                    from == SIDE && to == MAIN && room == null -> {
                        val obj = flat.getOrNull(fromSub - QUICK_IDS) ?: return@drag
                        val (k, slot) = seatSlot(toSub) ?: return@drag
                        place(obj, k, slot)
                    }
                    from == MAIN && to == MAIN -> {
                        val (k, slot) = seatSlot(fromSub) ?: return@drag
                        val (k2, slot2) = seatSlot(toSub) ?: return@drag
                        hand(k, slot, k2, slot2)
                    }
                    from == MAIN && to == SIDE -> {
                        val (k, slot) = seatSlot(fromSub) ?: return@drag
                        if (room == null) setSlot(k, slot, null) else slotObj(k, slot)?.let { plan(party, working(party), room, k, TeamMove.DROP, it) }
                    }
                }
            },
        )
    }

    /** Seat [k]'s rune pouch on a tab: planned there or carried over, else (a person) what's in their own pouch. */
    private fun pouchAt(plan: TeamSetup, party: TobParty, k: Int, room: TobRoom?): List<InvObj?> {
        val keys = (listOf<TobRoom?>(null) + TobRoom.entries.take((room?.ordinal ?: -1) + 1)).map { TeamSetup.pouchKey(it) }.reversed()
        keys.firstNotNullOfOrNull { plan.pouch(it, k)?.takeIf { p -> p.isNotEmpty() } }?.let { return List(POUCH) { i -> it.getOrNull(i) } }
        val wearer = party.group.seats[k].person?.let(::online) ?: return List(POUCH) { null }
        return List(POUCH) { i -> RunePouch.slot(wearer, i)?.let { (rune, n) -> InvObj(rune.asRSCM(RSCMType.OBJ), n) } }
    }

    /** The party's team to [size] seats (its people keep theirs; bots fill the rest), its plan matched to it. */
    private fun resize(party: TobParty, size: Int) {
        if (size < party.members.size || size !in 1..TobGroup.MAX_SIZE) return
        val roles = TobGroup.standardRoles(size)
        val old = party.group.seats
        party.group = party.group.copy(seats = roles.mapIndexed { i, role -> TobSeat(role, old.getOrNull(i)?.person, old.getOrNull(i)?.book ?: SeatBook.Standard) })
        party.reseat()
        val plan = party.teamSetup
        if (plan != null) {
            party.teamSetup = TeamSetup(party.group.seats.mapIndexed { i, s -> plan.seats.getOrNull(i)?.copy(role = s.role) ?: TeamSeat(s.role, s.book, null) }, party.group.settings, plan.rooms.mapValues { (_, l) -> List(size) { l.getOrNull(it) } }, plan.moves.filter { (it.from < size || it.from == TeamMove.DROP) && (it.to < size || it.to == TeamMove.DROP) && !(it.from == TeamMove.DROP && it.to == TeamMove.DROP) }, plan.pouches.mapValues { (_, l) -> List(size) { l.getOrNull(it) ?: emptyList() } }, plan.name, plan.desc, plan.kind)
        }
        regear(party)
    }

    /** Takes bot seat [k] out of the team: the seats after it move up, its gear, pouch, trades and drops go with it. */
    private fun removeSeat(party: TobParty, k: Int) {
        val size = party.group.size
        if (k !in 0 until size || size <= party.members.size || size <= 1 || party.group.seats[k].person != null) return
        val roles = TobGroup.standardRoles(size - 1)
        val kept = party.group.seats.filterIndexed { i, _ -> i != k }
        party.group = party.group.copy(seats = roles.mapIndexed { i, role -> TobSeat(role, kept[i].person, kept[i].book) })
        party.reseat()
        val plan = party.teamSetup ?: return regear(party)
        fun moved(i: Int): Int = if (i == TeamMove.DROP) i else if (i > k) i - 1 else i
        party.teamSetup =
            TeamSetup(
                party.group.seats.mapIndexed { i, seat -> (plan.seats.filterIndexed { j, _ -> j != k }.getOrNull(i) ?: TeamSeat(seat.role, seat.book, null)).copy(role = seat.role) },
                party.group.settings,
                plan.rooms.mapValues { (_, l) -> l.filterIndexed { j, _ -> j != k } },
                plan.moves.filter { it.from != k && it.to != k }.map { it.copy(from = moved(it.from), to = moved(it.to)) },
                plan.pouches.mapValues { (_, l) -> l.filterIndexed { j, _ -> j != k } },
                plan.name,
                plan.desc,
                plan.kind,
            )
        regear(party)
    }

    /** Save team: over the team it was loaded from (or as a copy), else into the first free slot of its size. */
    private suspend fun saveTeam(access: ProtectedAccess, party: TobParty, tab: Int) {
        val player = access.player
        val size = party.group.size
        if (size < TeamSetups.MIN_SIZE) return access.mes("Teams of ${TeamSetups.MIN_SIZE} or more can be saved.")
        val from = party.teamSlot.takeIf { it >= 0 && TeamSetups.sizeOf(it) == size && TeamSetups.get(player, it) != null }
        val free = (0 until TeamSetups.PER_SCALE).map { TeamSetups.index(size, it) }.firstOrNull { TeamSetups.get(player, it) == null }
        var slot = from ?: free
        if (from != null) {
            val pick = if (testString != null) 0 else access.menu("Save ${working(party).name.ifEmpty { "this team" }}", "Overwrite", "Save as copy", "Cancel")
            slot = when (pick) { 0 -> from; 1 -> free; else -> return open(access, Screen.BuildTeam, tab) }
        }
        if (slot == null) {
            access.mes("All three ${SIZE_LABELS[size]} slots are full: delete one in the Team Library first.")
            return open(access, Screen.BuildTeam, tab)
        }
        if (working(party).name.isEmpty() || (from != null && slot != from)) {
            val name = (testString ?: access.stringDialog("Team name:")).trim().take(NAME_MAX)
            party.teamSetup = working(party).copy(name = name.ifEmpty { teamName(size, TeamSetups.slotOf(slot)) })
        }
        TeamSetups.save(player, slot, capture(party).copy(saved = System.currentTimeMillis()))
        party.teamSlot = slot
        access.mes("Saved ${working(party).name}: everyone's gear, the room plans and their trades and drops.")
        open(access, Screen.BuildTeam, tab)
    }

    /** A team's share code, in the chat box (Copy setup and Export code); Import code reads one back. */
    private fun exportCode(access: ProtectedAccess, team: TeamSetup) {
        val code = TeamCodes.export(team)
        access.mes("Team code for ${team.name.ifEmpty { "this team" }}: $code")
        access.mes("Anyone can load it with Import code in their Team Library.")
    }

    private fun plan(party: TobParty, plan: TeamSetup, room: TobRoom, from: Int, to: Int, item: InvObj) {
        val others = plan.moves.filterNot { it.room == room && it.from == from && it.obj == item.id }
        if (others.size >= TeamSetups.MAX_MOVES) return
        party.teamSetup = plan.copy(moves = others + TeamMove(room, from, to, item.id, item.count))
    }

    private fun who(party: TobParty, k: Int, viewer: Player): String {
        val seat = party.group.seats[k]
        return when (seat.person) {
            null -> "Bot"
            viewer.username -> "You"
            else -> seat.person
        }
    }

    /* ---- Saved Teams: the team library */

    /** A row of a library: what it shows and its icons (inv tob_board slot, and whether the seat is a bot); [fav] null: no star. */
    private class Entry(
        val name: String,
        val desc: String,
        val scale: String,
        val kind: String,
        val icons: List<Pair<InvObj?, Boolean>>,
        val fav: Boolean? = null,
        val kindColour: Int = WHITE,
        val whenText: String = "",
    )

    private fun clean(s: String): String = s.replace("|", "/").replace(";", ",").replace("~", "-")

    private fun libraryDraw(access: ProtectedAccess, rows: List<Entry>, sel: Int, empty: String, ops: String = "") {
        val inv = boardInv(access.player)
        inv.fillNulls()
        val text =
            rows.withIndex().joinToString("|") { (r, e) ->
                val icons =
                    e.icons.take(ICONS).withIndex().joinToString("~") { (i, ic) ->
                        val slot = r * ICONS + i
                        ic.first?.let { inv[slot] = it }
                        "${if (ic.first != null) slot else -1},${if (ic.second) 1 else 0}"
                    }
                val fav = when (e.fav) { null -> "-"; true -> "1"; false -> "0" }
                "$fav;${clean(e.name)};${clean(e.desc)};${e.scale};${e.kind};${e.kindColour};${clean(e.whenText)};$icons"
            }
        access.runClientScript(LIBRARY.asRSCM(RSCMType.CLIENTSCRIPT), text, sel, empty, ops)
    }

    private fun teamIcons(team: TeamSetup, party: TobParty): List<Pair<InvObj?, Boolean>> =
        team.seats.mapIndexed { k, seat ->
            val weapon = seat.gear?.weapon ?: TeamBoardHooks.kit(TobRoom.MAIDEN, team.size, k, seat.role, seat.book)?.weapon
            weapon to (party.group.seats.getOrNull(k)?.person == null)
        }

    private fun ago(ms: Long): String {
        if (ms <= 0) return ""
        val mins = (System.currentTimeMillis() - ms) / 60_000
        return when {
            mins < 1 -> "just now"
            mins < 60 -> "$mins minute${if (mins == 1L) "" else "s"} ago"
            mins < 60 * 24 -> (mins / 60).let { "$it hour${if (it == 1L) "" else "s"} ago" }
            mins < 60 * 48 -> "yesterday"
            mins < 60 * 24 * 7 -> "${mins / 60 / 24} days ago"
            mins < 60 * 24 * 14 -> "last week"
            else -> "${mins / 60 / 24 / 7} weeks ago"
        }
    }

    /** Build Team's item search, a player at a time (kept while the server runs). */
    private val itemSearches = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Items whose name has [query] in it, one per name, closest names first, at most [SEARCH_MAX]. */
    private fun searchItems(query: String): List<Int> {
        val q = query.lowercase()
        return ServerCacheManager.getItems().values.asSequence()
            .filter { !it.isCert && !it.isPlaceholder && it.name.isNotBlank() && it.name != "null" && it.name.lowercase().contains(q) }
            .groupBy { it.name.lowercase() }.values.map { same -> same.minBy { it.id } }
            .sortedWith(compareBy({ if (it.name.lowercase() == q) 0 else if (it.name.lowercase().startsWith(q)) 1 else 2 }, { it.name.length }, { it.name }))
            .take(SEARCH_MAX).map { it.id }
    }

    /** The Team Library's search text, a player at a time (kept while the server runs). */
    private val searches = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun savedTeams(access: ProtectedAccess, s: State, party: TobParty): View {
        val player = access.player
        class Slot(val name: String, val team: TeamSetup, val size: Int, val index: Int)
        val scale = s.tab.coerceIn(0, TEAM_TABS.size - 1)
        val kindFilter = s.pick % TeamSetup.KINDS.size
        val query = searches[player.username].orEmpty()
        val all = ArrayList<Slot>()
        for (size in TeamSetups.MIN_SIZE..TeamSetups.MAX_SIZE) {
            for (n in 0 until TeamSetups.PER_SCALE) {
                val index = TeamSetups.index(size, n)
                val team = TeamSetups.get(player, index) ?: continue
                all += Slot(team.name.ifEmpty { teamName(size, n) }, team, size, index)
            }
        }
        for ((name, size) in SERVER_TEAMS) all += Slot(name, serverTeam(party, size), size, -1)
        val slots =
            all.filter { (scale == 0 || it.size == scale) && (kindFilter == 0 || it.team.kind == kindFilter) && (query.isEmpty() || "${it.name} ${it.team.desc}".contains(query, ignoreCase = true)) }
                .sortedWith(compareBy<Slot>({ if (it.team.fav) 0 else 1 }, { if (it.index < 0) 1 else 0 }, { it.size }, { it.team.kind }))
        val sel = slots.getOrNull(s.sel)
        val rows =
            slots.map {
                val kind = if (it.index < 0) "Server" else TeamSetup.KINDS[it.team.kind].ifEmpty { "-" }
                Entry(
                    it.name,
                    it.team.desc.ifEmpty { if (it.index < 0) "The bots' own team: nothing planned" else summary(it.team) },
                    SIZE_LABELS[it.size] ?: "",
                    kind,
                    teamIcons(it.team, party),
                    fav = if (it.index < 0) null else it.team.fav,
                    kindColour = when (kind) { "Speed" -> CYAN; "Money" -> YELLOW; else -> GREY },
                    whenText = if (it.index < 0) "built in" else ago(it.team.saved),
                )
            }
        val foot = ArrayList<Item>()
        foot += text(sel?.let { "Selected: ${it.name} (${SIZE_LABELS[it.size]}${TeamSetup.KINDS[it.team.kind].let { k -> if (k.isEmpty()) "" else ", $k" }})" } ?: "Select a team.", WHITE)
        if (sel != null) {
            if (sel.index >= 0) {
                foot += stone(if (confirming(s, DELETE, sel.index)) "Confirm delete" else "Delete", RED, right = true) {
                    if (confirming(s, DELETE, sel.index)) {
                        TeamSetups.delete(player, sel.index)
                        if (party.teamSlot == sel.index) party.teamSlot = -1
                        update(player) { State(it.screen, it.tab, -1, it.pick, 0) }
                        access.mes("${sel.name} deleted.")
                    } else confirm(player, DELETE, sel.index)
                }
                foot += stone("Duplicate", right = true) {
                    val free = (0 until TeamSetups.PER_SCALE).map { TeamSetups.index(sel.size, it) }.firstOrNull { TeamSetups.get(player, it) == null }
                    if (free == null) access.mes("All three ${SIZE_LABELS[sel.size]} slots are full.")
                    else {
                        TeamSetups.save(player, free, sel.team.copy(name = "${sel.name} (copy)".take(NAME_MAX), saved = System.currentTimeMillis(), fav = false))
                        access.mes("Duplicated ${sel.name}.")
                    }
                }
            }
            foot += stone("Export code", right = true) { exportCode(access, sel.team.copy(name = sel.name)) }
            foot += stone("Preview", right = true) { preview(access, party, sel.team.copy(name = sel.name), sel.index) }
            foot += stone("Edit team", YELLOW, right = true) {
                if (load(access, party, sel.team)) {
                    party.teamSlot = sel.index
                    open(access, Screen.BuildTeam)
                }
            }
            foot += stone("Use this team", GREEN, right = true) {
                if (load(access, party, sel.team)) {
                    party.teamSlot = sel.index
                    open(access, Screen.Roles)
                }
            }
        }
        fun count(size: Int): Int = all.count { it.size == size && it.index >= 0 }
        return View(
            header =
                TEAM_TABS.mapIndexed { i, label -> stone(if (i == 0) label else "$label (${count(i)})", on = scale == i) { update(player) { State(it.screen, i, -1, it.pick, 0) } } } +
                    TeamSetup.KINDS.mapIndexed { i, k -> stone(k.ifEmpty { "All" }, right = true, on = kindFilter == i) { update(player) { State(it.screen, it.tab, -1, i, 0) } } },
            tabs =
                listOf(
                    text("Search"),
                    Item(query.ifEmpty { "Type to search names and descriptions" }, if (query.isEmpty()) GREY else WHITE, FIELD, op = "Search") {
                        searches[player.username] = (testString ?: access.stringDialog("Search teams:")).trim().take(NAME_MAX)
                        open(access, Screen.SavedTeams, scale)
                    },
                    stone("+ New team", GREEN, right = true) {
                        party.teamSetup = null
                        party.teamSlot = -1
                        open(access, Screen.BuildTeam)
                    },
                    stone("Import code", right = true) { importCode(access, party) },
                ),
            footer = foot,
            draw = { libraryDraw(access, rows, s.sel, if (all.isEmpty()) "No saved teams yet: build one, then Save team." else "No saved teams match.", "Preview;Edit") },
            main = main@{ sub, op ->
                val r = sub / LIB_IDS - 1
                val row = slots.getOrNull(r) ?: return@main
                if (sub % LIB_IDS in STAR_IDS && row.index >= 0) return@main TeamSetups.setFav(player, row.index, !row.team.fav)
                if (sub % LIB_IDS == KIND_ID && row.index >= 0) return@main TeamSetups.setKind(player, row.index, (row.team.kind + 1) % TeamSetup.KINDS.size)
                if (op == 2) return@main preview(access, party, row.team.copy(name = row.name), row.index)
                if (op == 3) {
                    if (load(access, party, row.team)) {
                        party.teamSlot = row.index
                        open(access, Screen.BuildTeam)
                    }
                    return@main
                }
                update(player) { State(it.screen, it.tab, r, it.pick, 0) }
            },
        )
    }

    /** A library team shown in Build Team without losing the party's own: what was loaded before, to go back to. */
    private class Previewing(val setup: TeamSetup?, val group: TobGroup, val slot: Int, val shown: TeamSetup?)

    private val previews = HashMap<String, Previewing>()

    /** Preview: [team] loads into Build Team (every seat's gear, room by room); Back puts the party's own team back unless it was changed. */
    private fun preview(access: ProtectedAccess, party: TobParty, team: TeamSetup, slot: Int) {
        val player = access.player
        if (party.members.size > team.size) return access.mes("Your party has more people than that team has seats.")
        val before = previews[player.username] ?: Previewing(party.teamSetup, party.group, party.teamSlot, null)   // previewing another: back still goes to the party's own
        loadTeam(player, party, team, quiet = true)
        previews[player.username] = Previewing(before.setup, before.group, before.slot, party.teamSetup)
        party.teamSlot = slot
        open(access, Screen.BuildTeam)
    }

    /** Build Team's foot while previewing a library team: back to the library (the party's own team back, unless this one was changed) or keep it. */
    private fun previewFoot(access: ProtectedAccess, party: TobParty): List<Item> {
        val player = access.player
        val p = previews[player.username] ?: return emptyList()
        val changed = party.teamSetup !== p.shown
        return listOf(
            text(if (changed) "Previewing: changed, so it stays loaded." else "Previewing: your own team comes back when you go back.", if (changed) YELLOW else WHITE),
            stone("Back to library", right = true) {
                previews.remove(player.username)
                if (party.teamSetup === p.shown) {
                    party.group = p.group.copy(seats = p.group.seats.map { s -> s.copy(person = s.person?.takeIf { it in party.members }) })
                    party.teamSetup = p.setup
                    party.teamSlot = p.slot
                    party.reseat()
                    regear(party)
                }
                open(access, Screen.SavedTeams)
            },
            stone("Keep and edit", GREEN, right = true) {
                previews.remove(player.username)
                access.mes("${working(party).name.ifEmpty { "That team" }} is now your party's team.")
            },
        )
    }

    private suspend fun importCode(access: ProtectedAccess, party: TobParty) {
        val player = access.player
        val code = testString ?: access.stringDialog("Team code:")
        val team = TeamCodes.import(code)?.takeIf { t -> (t.seats.mapNotNull { it.gear } + t.rooms.values.flatten().filterNotNull()).all { g -> (g.worn + g.pack).all { it == null || ServerCacheManager.getItem(it.id) != null } } }
        if (team == null) {
            access.mes("No team has that code.")
            return open(access, Screen.SavedTeams)
        }
        if (team.size !in TeamSetups.MIN_SIZE..TeamSetups.MAX_SIZE) return access.mes("That team's size can't be saved.")
        val free = (0 until TeamSetups.PER_SCALE).map { TeamSetups.index(team.size, it) }.firstOrNull { TeamSetups.get(player, it) == null }
        if (free == null) {
            access.mes("All three ${SIZE_LABELS[team.size]} slots are full: delete one first.")
            return open(access, Screen.SavedTeams)
        }
        TeamSetups.save(player, free, team.copy(saved = System.currentTimeMillis()))
        access.mes("Imported ${team.name.ifEmpty { "a team" }} (${SIZE_LABELS[team.size]}).")
        open(access, Screen.SavedTeams, team.size)
    }

    private fun load(access: ProtectedAccess, party: TobParty, team: TeamSetup): Boolean {
        if (party.members.size > team.size) {
            access.mes("Your party has more people than that team has seats.")
            return false
        }
        loadTeam(access.player, party, team)
        return true
    }

    /* ---- Saved Procedures: a library a room */

    private fun planRoom(tab: Int): PlanRoom = PlanRoom.entries.getOrElse(tab) { PlanRoom.Maiden }

    private fun describe(plan: RoomPlan): String {
        val counts = plan.seats.mapIndexed { i, s -> i to s.lines.values.sumOf { it.size } + s.values.size }.filter { it.second > 0 }
        return if (counts.isEmpty()) "Nothing planned" else counts.joinToString(", ") { (i, n) -> "P${i + 1}: $n" }
    }

    private fun planIcons(plan: RoomPlan): List<Pair<InvObj?, Boolean>> =
        plan.seats.take(ICONS).map { seat ->
            val first = seat.lines.values.flatten().firstOrNull()
            (first?.let { m -> ATTACK_ICONS[m.letter]?.let { InvObj(icon(it), 1) } }) to true
        }

    private fun savedProcedures(access: ProtectedAccess, s: State, party: TobParty): View {
        val player = access.player
        val room = planRoom(s.tab)
        val current = TobPlans.plan(party.leader, room)
        val from = TobPlans.loadedFrom(party.leader, room)
        val saved = (1..SavedProcedures.PER_ROOM).map { SavedProcedures.get(player, room, it) }
        val rows =
            listOf(Entry("Server procedure", "The bots' own, from Blert's raids", "", if (current == null) "In use" else "", emptyList())) +
                saved.mapIndexed { i, p ->
                    Entry("Plan ${i + 1}", p?.plan?.let(::describe) ?: "Empty", p?.let { SIZE_LABELS[it.size] } ?: "", if (current != null && from == i + 1) "In use" else "", p?.plan?.let(::planIcons) ?: emptyList())
                }
        val slot = s.sel
        val foot = ArrayList<Item>()
        foot += text(if (slot in 0..SavedProcedures.PER_ROOM) "Selected: ${rows[slot].name}" else "Select a plan.", WHITE)
        if (slot == 0) foot += stone("Use", GREEN, right = true) { TobPlans.set(party.leader, room, null).also { access.mes("${room.label}: the bots play the server's procedure.") } }
        if (slot in 1..SavedProcedures.PER_ROOM) {
            val p = saved[slot - 1]
            if (p != null) {
                foot += stone(if (confirming(s, DELETE, slot)) "Confirm delete" else "Delete", RED, right = true) {
                    if (confirming(s, DELETE, slot)) {
                        SavedProcedures.delete(player, room, slot)
                        clearConfirm(player)
                        access.mes("${room.label} plan $slot deleted.")
                    } else confirm(player, DELETE, slot)
                }
            }
            if (current != null) {
                foot += stone(if (p != null && confirming(s, OVERWRITE, slot)) "Confirm overwrite" else "Save here", right = true) {
                    if (p != null && !confirming(s, OVERWRITE, slot)) confirm(player, OVERWRITE, slot)
                    else {
                        SavedProcedures.save(player, room, slot, SavedProcedure(party.group.size, current))
                        TobPlans.set(party.leader, room, current, slot)
                        clearConfirm(player)
                        access.mes("${room.label} plan saved as plan $slot.")
                    }
                }
            }
            if (p != null) {
                foot += stone("Edit", YELLOW, right = true) {
                    TobPlans.set(party.leader, room, p.plan, slot)
                    open(access, Screen.BuildProcedure, s.tab)
                }
                foot += stone("Use this plan", GREEN, right = true) {
                    TobPlans.set(party.leader, room, p.plan, slot)
                    if (p.size != party.group.size) access.mes("Plan $slot was written for a ${SIZE_NAMES[p.size]}; your team is a ${SIZE_NAMES[party.group.size]}.")
                    access.mes("${room.label}: the bots play plan $slot.")
                }
            }
        }
        return View(
            header =
                PlanRoom.entries.mapIndexed { i, r -> stone(r.label, if (r.botsPlay) ORANGE else GREY, on = s.tab == i) { update(player) { State(it.screen, i, -1, 0, 0) } } } +
                    stone("Build Procedure", YELLOW, right = true) { open(access, Screen.BuildProcedure, s.tab) },
            tabs =
                listOf(
                    text("${room.label}: your bots play ${if (current == null) "the server's procedure" else if (from > 0) "plan $from" else "your edited plan"}.", WHITE),
                    text(if (room.botsPlay) "" else "Bots don't play ${room.label} yet: plans are kept for when they do.", GREY, right = true),
                ),
            footer = foot,
            draw = { libraryDraw(access, rows, s.sel, "") },
            main = { sub, _ -> if (sub / LIB_IDS - 1 in rows.indices) update(player) { State(it.screen, it.tab, sub / LIB_IDS - 1, 0, 0) } },
        )
    }

    /* ---- Build Procedure: a panel a seat */

    private fun store(party: TobParty, plan: RoomPlan) = TobPlans.set(party.leader, plan.room, plan, 0)

    private fun roleName(role: NyloRole, size: Int): String =
        when (role) {
            NyloRole.Freezer -> "North freezer"
            NyloRole.Mage -> if (size >= 4) "South freezer" else "Mage (freezer)"
            NyloRole.Ranger -> "Range"
            NyloRole.Melee -> "Melee"
        }

    /** Seat [k] takes the next role the team's size has, swapping with whoever held it. */
    private fun nextRole(party: TobParty, k: Int) {
        val seats = party.group.seats
        val roles = TobGroup.standardRoles(seats.size).distinct()
        if (roles.size < 2) return
        val next = roles[(roles.indexOf(seats[k].role) + 1) % roles.size]
        val j = seats.indexOfFirst { it.role == next }
        val updated = seats.toMutableList()
        if (j >= 0) updated[j] = seats[j].copy(role = seats[k].role)
        updated[k] = seats[k].copy(role = next)
        party.group = party.group.copy(seats = updated)
        party.teamSetup?.let { plan -> party.teamSetup = plan.copy(seats = plan.seats.mapIndexed { i, t -> t.copy(role = updated.getOrNull(i)?.role ?: t.role) }) }
        regear(party)
    }

    /** The `::maidenplan` code of a Maiden plan, seat by seat in its roles. */
    private fun maidenCode(plan: RoomPlan, party: TobParty): String =
        party.group.seats.withIndex().joinToString(",") { (k, seat) ->
            val sp = plan.seat(k)
            val role = when (seat.role) { NyloRole.Freezer -> 'f'; NyloRole.Mage -> 'm'; NyloRole.Ranger -> 'r'; NyloRole.Melee -> 'e' }
            val lines = listOf("open", "p70", "p50", "p30").joinToString(".") { key -> sp.lines[key].orEmpty().joinToString("") { it.code() } }
            "$role${if (sp.values["spec"] == 1) 'b' else 'a'}${sp.values["lb"] ?: 0}.$lines"
        }

    private fun buildProcedure(access: ProtectedAccess, s: State, party: TobParty): View {
        val player = access.player
        val room = planRoom(s.tab)
        val size = party.group.size
        val plan = TobPlans.plan(party.leader, room) ?: TeamBoardHooks.defaultPlan(room, party.group.roles) ?: RoomPlan(room, emptyList())
        val rows = PlanSchema.rows(room)
        val settings = rows.filterIsInstance<PlanSchema.Setting>()
        val lines = rows.filterIsInstance<PlanSchema.Line>()
        val inv = boardInv(player)
        val pickSeat = if (s.pick > 0) (s.pick - 1) / 8 else -1
        val pickLine = if (s.pick > 0) lines.getOrNull((s.pick - 1) % 8) else null
        val replacing = s.sel
        val iconSlots = LinkedHashMap<String, Int>()
        fun iconSlot(letter: Char): Int {
            val name = ATTACK_ICONS[letter] ?: return -1
            return iconSlots.getOrPut(name) { iconSlots.size }
        }
        fun chip(line: PlanSchema.Line, m: PlanMove, first: Boolean): String {
            val pick = PlanSchema.pick(room, m.letter)
            val name = (if (first && line.key == "open") "Prefire: " else "") + (pick?.name ?: m.letter.toString())
            val aimed = line.aimed && pick != null && m.letter != 'u'
            val target = if (aimed && pick!!.atCrab) (if (m.target.isEmpty()) "any target" else "on ${PlanSchema.targetName(m.target).substringAfter(' ').let { if (it == "her") "Maiden" else "${m.target[0]}0s $it" }}") else ""
            val dist = if (line.aimed && pick != null && pick.range > 0) (if (m.dist > 0) "from ${m.dist} tile${if (m.dist == 1) "" else "s"}" else "any distance") else ""
            val colour = if (m.letter in SPEC_LETTERS) 0xe8a0ff else WHITE
            return "${iconSlot(m.letter)},${clean(name)},$target,$dist,$colour"
        }
        val hasSpec = lines.isNotEmpty()
        val text =
            (0 until size).joinToString("|") { k ->
                val seat = plan.seat(k)
                val stones =
                    (listOf("Role: <col=ffffff>${roleName(party.group.seats[k].role, size)}</col>") +
                        settings.map { r -> "${r.label}${if (r.team) " (team)" else ""}: <col=ffffff>${r.show(PlanSchema.value(plan, r, size, k))}</col>" }).joinToString("~")
                val all = lines.flatMap { seat.lines[it.key].orEmpty() }
                val start = if (settings.any { it.key == "spec" } && PlanSchema.value(plan, settings.first { it.key == "spec" }, size, k) == 1) 95 else 100
                val lb = settings.firstOrNull { it.key == "lb" }?.let { PlanSchema.value(plan, it, size, k) } ?: 0
                val surges = all.count { it.letter == 'u' }
                val used = all.sumOf { SPEC_COST[it.letter] ?: 0 }
                val cap = start + (if (start == 95) 10 else 0) + 10 * lb + 25 * surges
                val why = "$start%" + (if (start == 95) " + 10% (first regen)" else "") + (if (lb > 0) " + $lb LB cycle${if (lb == 1) "" else "s"}" else "") + (if (surges > 0) " + ${surges * 25}% (surge)" else "")
                val energy = if (hasSpec) "$used% used of $cap%`${(used * 100 / maxOf(1, cap)).coerceAtMost(100)}`${if (used > cap) RED else GREEN}`$why" else ""
                val phases = lines.joinToString("^") { line -> "${line.label}`${line.note}`" + seat.lines[line.key].orEmpty().withIndex().joinToString("~") { (i, m) -> chip(line, m, i == 0) } }
                "${if (party.group.seats[k].person == null) "BOT" else "PLAYER"};Player ${k + 1};$stones;$energy;$phases"
            }
        val pickOrder = pickLine?.let { l -> l.picks.filter { it.letter in SPEC_LETTERS } + l.picks.filter { it.letter !in SPEC_LETTERS } }.orEmpty()
        val picker =
            if (pickLine == null) ""
            else {
                val specs = pickLine.picks.filter { it.letter in SPEC_LETTERS }
                val attacks = pickLine.picks.filter { it.letter !in SPEC_LETTERS }
                val groups = listOf("Specs" to specs, (if (pickLine.aimed) "Attacks (at Maiden or a crab)" else "Attacks") to attacks).filter { it.second.isNotEmpty() }
                val title = if (replacing >= 0) "Change this line, Player ${pickSeat + 1}" else "Add to ${pickLine.label}, Player ${pickSeat + 1}"
                "$title^" + groups.joinToString("^") { (g, picks) -> "$g;" + picks.joinToString("~") { "${PICK_ICONS + iconSlotOf(it.letter)},${it.name}${SPEC_COST[it.letter]?.let { c -> " ($c%)" } ?: ""},${if (it.letter in SPEC_LETTERS) 0xe8a0ff else WHITE}" } }
            }
        val draw = {
            inv.fillNulls()
            for ((name, slot) in iconSlots) inv[slot] = InvObj(icon(name), 1)
            for ((letter, name) in ATTACK_ICONS) inv[PICK_ICONS + iconSlotOf(letter)] = InvObj(icon(name), 1)
            access.runClientScript(PROC.asRSCM(RSCMType.CLIENTSCRIPT), text, picker)
        }
        return View(
            header =
                PlanRoom.entries.mapIndexed { i, r -> stone(r.label, if (r.botsPlay) ORANGE else GREY, on = s.tab == i) { update(player) { State(it.screen, i, -1, 0, 0) } } } +
                    listOf(
                        text("Start from:", GREY, right = true),
                        stone("Server default: ${SIZE_LABELS[size]}", CYAN, right = true) {
                            TobPlans.set(party.leader, room, null)
                            access.mes("${room.label}: loaded the ${SIZE_LABELS[size]} procedure the bots run today.")
                        },
                        stone("Saved", right = true) { open(access, Screen.SavedProcedures, s.tab) },
                    ),
            tabs =
                if (room == PlanRoom.Maiden)
                    listOf(
                        stone("Specs only", on = true) {},
                        stone("Full chart (after the playtest)", GREY) { access.mes("Full chart comes after the specs-only playtest.") },
                        text("Every line up to the 70s (prefire first), then the specs and set attacks per phase, each on a target you pick.", GREY),
                        stone("Export for ::maidenplan", GREEN, right = true) { access.mes("Type in game: ::maidenplan ${maidenCode(plan, party)}") },
                    )
                else listOf(text(if (room.botsPlay) "Your bots play this plan in ${room.label}." else "Bots don't play ${room.label} yet: the plan is kept for when they do.", GREY)),
            draw = draw,
            main = main@{ sub, op ->
                val k = sub / PROC_IDS
                val local = sub % PROC_IDS
                if (k !in 0 until size) return@main
                val seat = plan.seat(k)
                if (local < SETTING_IDS) {
                    if (local < SETTING_AT) return@main
                    val i = (local - SETTING_AT) / ITEM_IDS_STEP
                    if (i == 0) return@main nextRole(party, k)
                    val r = settings.getOrNull(i - 1) ?: return@main
                    val v = PlanSchema.value(plan, r, size, k)
                    val next =
                        if (r.options.isEmpty()) (if (op == 2) v - 1 else v + 1).let { if (it > r.max) r.min else if (it < r.min) r.max else it }
                        else (v + if (op == 2) r.options.size - 1 else 1) % r.options.size
                    store(party, if (r.team) plan.copy(team = plan.team + (r.key to next)) else plan.withSeat(k, seat.copy(values = seat.values + (r.key to next))))
                    return@main
                }
                if (local < CHIP_IDS) return@main
                val p = (local - CHIP_IDS) / PHASE_IDS
                val rem = (local - CHIP_IDS) % PHASE_IDS
                val line = lines.getOrNull(p) ?: return@main
                if (rem in ADD_ID until ADD_ID + ITEM_IDS_STEP) {
                    update(player) { State(it.screen, it.tab, -1, 1 + k * 8 + p, 0) }
                    return@main
                }
                val moves = seat.lines[line.key].orEmpty()
                val c = rem / CHIP_STRIDE
                val part = rem % CHIP_STRIDE
                val m = moves.getOrNull(c) ?: return@main
                val pick = PlanSchema.pick(room, m.letter)
                val targets = PlanSchema.targets(line.phase)
                val changed: PlanMove? =
                    when (part) {
                        CHIP_LABEL -> {
                            update(player) { State(it.screen, it.tab, c, 1 + k * 8 + p, 0) }
                            return@main
                        }
                        in CHIP_TARGET until CHIP_TARGET + ITEM_IDS_STEP -> {
                            val i = targets.indexOf(m.target).coerceAtLeast(0)
                            m.copy(target = targets[(i + if (op == 2) targets.size - 1 else 1) % targets.size])
                        }
                        in CHIP_DIST until CHIP_DIST + ITEM_IDS_STEP -> if (pick != null && pick.range > 0) m.copy(dist = ((m.dist + if (op == 2) -1 else 1) + pick.range + 1) % (pick.range + 1)) else m
                        in CHIP_DELETE until CHIP_DELETE + ITEM_IDS_STEP -> null
                        else -> m
                    }
                val list = if (changed == null) moves.filterIndexed { i, _ -> i != c } else moves.mapIndexed { i, x -> if (i == c) changed else x }
                store(party, plan.withSeat(k, seat.copy(lines = seat.lines + (line.key to list))))
            },
            overlay = overlay@{ sub, _ ->
                if (sub >= PICK_OPTIONS && sub < CANCEL_ID && pickLine != null) {
                    val pick = pickOrder.getOrNull((sub - PICK_OPTIONS) / PICK_STRIDE) ?: return@overlay
                    val seat = plan.seat(pickSeat)
                    val moves = seat.lines[pickLine.key].orEmpty()
                    val made = PlanMove(pick.letter, 0)
                    val list =
                        if (replacing in moves.indices) moves.mapIndexed { i, x -> if (i == replacing) made.copy(target = if (pick.atCrab) x.target else "") else x }
                        else if (moves.size < MAX_CHIPS) moves + made
                        else moves
                    store(party, plan.withSeat(pickSeat, seat.copy(lines = seat.lines + (pickLine.key to list))))
                }
                update(player) { State(it.screen, it.tab, -1, 0, 0) }
            },
        )
    }

    private fun iconSlotOf(letter: Char): Int = ATTACK_ICONS.keys.indexOf(letter).coerceAtLeast(0)

    /* ---- Assign Roles: a card a seat */

    private fun roles(access: ProtectedAccess, s: State, party: TobParty): View {
        val player = access.player
        val seats = party.group.seats
        val leader = party.leader == player.username
        val people = party.members
        val picked = (if (leader) people.getOrNull(s.sel) else null) ?: player.username
        val inv = boardInv(player)
        val plan = working(party)
        fun shown(name: String): String = if (name == player.username) "You" else name
        val cards =
            seats.mapIndexed { k, seat ->
                val sitting = seat.person
                val seated = sitting == picked
                val canStand = seated && (leader || picked == player.username)
                val button = if (canStand) "Stand up" else if (seated) "Seated" else if (picked == player.username) "Sit here" else "Sit ${shown(picked)}"
                val whoText = when (sitting) { null -> "Bot"; party.leader -> "${shown(sitting)}, leading"; else -> shown(sitting) }
                val book = plan.seats.getOrNull(k)?.gear?.book?.ordinal ?: 0
                "${ORBS[k % ORBS.size]};Player ${k + 1};$whoText;${if (sitting == null) CYAN else GREEN};$button;${if (seated && !canStand) GREY else if (canStand) ORANGE else YELLOW};${if (seated) YELLOW else 0x14110d};${if (inv[k] != null || plan.seats.getOrNull(k)?.gear?.weapon != null || kit(party, k, TobRoom.MAIDEN)?.weapon != null) k else -1};$book"
            }
        val peopleText =
            people.joinToString("|") { name ->
                val at = seats.indexOfFirst { it.person == name }
                val on = name == picked
                "${shown(name)}${if (name == party.leader) " (leader)" else ""};${if (at < 0) "no seat" else "orb ${at + 1}"};${if (on) YELLOW else ORANGE};${if (on) TAB_ON else STONE_BG}"
            }
        val allBots = seats.all { it.person == null }
        val help = if (allBots) "Every seat is a bot: Use team, then walk into the Theatre and you watch them from outside the barrier. Sit here to take a seat again." else if (people.size == 1) "Pick a seat for yourself (or Stand up to fill every seat with bots and watch). You stay the leader in any seat." else if (leader) "Click a person, then Sit here on a seat. You start the rooms from any seat." else "Take a free seat. ${party.leader} starts the rooms."
        val unseated = people.filter { name -> seats.none { it.person == name } }
        val note = if (allBots) "All bots: ${if (leader) "you watch" else "${party.leader} and the party watch"} from outside the barrier." else if (unseated.isNotEmpty()) "${unseated.joinToString(", ") { shown(it) }} still need${if (unseated.size == 1) "s" else ""} a seat." else "Orb order: ${seats.joinToString(", ") { it.person?.let(::shown) ?: "bot" }}. ${if (leader) "You start" else "${party.leader} starts"} the rooms."
        return View(
            footer =
                listOf(
                    text(note, if (unseated.isEmpty() || allBots) GREEN else RED),
                    stone("Back", right = true) { open(access, Screen.SavedTeams) },
                    stone("Use team", GREEN, right = true) {
                        if (!leader) return@stone access.mes("Only the party leader can use a team.")
                        if (unseated.isNotEmpty() && !allBots) return@stone access.mes("Everyone needs a seat first (or everyone stands up, to watch the bots).")
                        access.ifClose()
                        access.mes(gearUp(party, player) ?: if (allBots) "Your bots fall in behind you, geared from the plan: walk into the Theatre and you watch them from outside the barrier." else "Your team falls in behind you, geared from its plan.")
                    },
                ),
            draw = {
                inv.fillNulls()
                for (k in seats.indices) (plan.seats.getOrNull(k)?.gear?.weapon ?: kit(party, k, TobRoom.MAIDEN)?.weapon)?.let { inv[k] = it }
                access.runClientScript(SEATS.asRSCM(RSCMType.CLIENTSCRIPT), peopleText, help, cards.joinToString("|"))
            },
            side = side@{ sub, _ ->
                val i = sub / PEOPLE_STRIDE
                if (!leader) return@side access.mes("Only the party leader seats others: take a free seat.")
                if (i in people.indices) update(player) { State(it.screen, it.tab, i, 0, 0) }
            },
            main = main@{ sub, _ ->
                val k = sub / CARD_IDS
                if (k !in seats.indices || sub % CARD_IDS !in CARD_BUTTON until CARD_BUTTON + 5) return@main
                val who = picked
                val sitting = seats[k].person
                if (sitting == who) {                          // Stand up: the seat goes to a bot (all bots: the party watches)
                    if (!leader && who != player.username) return@main
                    party.group = party.group.copy(seats = seats.toMutableList().also { it[k] = seats[k].copy(person = null) })
                    party.watching = party.group.seats.all { it.person == null }
                    regear(party)
                    for (name in party.members) online(name)?.takeIf { it !== player }?.mes("${player.displayName} stands ${if (who == player.username) "up" else who + " up"} from orb ${k + 1}.")
                    return@main
                }
                if (!leader && sitting != null) return@main access.mes("$sitting sits there.")
                party.watching = false
                val updated = seats.toMutableList()
                val from = seats.indexOfFirst { it.person == who }
                if (from >= 0) updated[from] = updated[from].copy(person = sitting)
                updated[k] = seats[k].copy(person = who)
                party.group = party.group.copy(seats = updated)
                regear(party)
                for (name in party.members) online(name)?.takeIf { it !== player }?.mes("${player.displayName} seats ${if (who == player.username) "themselves" else who} at orb ${k + 1}.")
            },
        )
    }

    /* ---- shared: the plan's gear room by room */

    fun working(party: TobParty): TeamSetup {
        val plan = party.teamSetup
        val seats = party.group.seats
        if (plan != null && plan.size == seats.size && plan.seats.map { it.role } == seats.map { it.role }) return plan
        return TeamSetup(seats.map { TeamSeat(it.role, it.book, null) }, party.group.settings).also { party.teamSetup = it }
    }

    private fun gearRoom(tab: Int): TobRoom? = if (tab == 0) null else TobRoom.entries.getOrNull(tab - 1)


    /** What seat [k] has on walking into [room] (null: the lobby), after the trades and drops before it. */
    private fun gearAt(plan: TeamSetup, party: TobParty, k: Int, room: TobRoom?, moves: Boolean = true): Pair<GearSetup?, String> {
        val seat = party.group.seats[k]
        if (room == null) {
            plan.seats[k].gear?.let { return it to "Gear: saved for this seat" }
            if (isBot(seat)) kit(party, k, TobRoom.MAIDEN)?.let { return it to "Gear: the bots' kit (nothing saved)" }
            return null to "Gear: nothing saved yet: gear up and press Use mine"
        }
        val planned = plan.planned(room, k)
        val before = TobRoom.entries.getOrNull(room.ordinal - 1)
        // a bot with nothing planned up to here wears the kit it's trained on; once its gear is planned it carries that on
        val ownPlan = plan.seats[k].gear != null || TobRoom.entries.take(room.ordinal).any { plan.planned(it, k) != null }
        val (base, source) =
            when {
                planned != null -> planned to "Gear: planned for ${room.label}"
                isBot(seat) && !ownPlan && kit(party, k, room) != null -> kit(party, k, room) to "Gear: the bots' ${room.label} kit"
                else -> gearAt(plan, party, k, before).first to "Gear: as it leaves ${before?.label ?: "the lobby"}"
            }
        return (if (moves) afterMoves(base, plan, room, k) else base) to source
    }

    /**
     * What bot seat [k] walks into [room] wearing and carrying by the party's plan (before that room's trades and drops,
     * which the bots carry out themselves), and its rune pouch; null gear when nothing is planned for it (its own kit).
     */
    fun botPlan(party: TobParty, k: Int, room: TobRoom): Pair<GearSetup?, List<InvObj?>?> {
        val plan = party.teamSetup?.takeIf { it.size == party.group.size } ?: return null to null
        val owned = plan.seats.getOrNull(k)?.gear != null || TobRoom.entries.take(room.ordinal + 1).any { plan.planned(it, k) != null }
        val gear = if (owned) gearAt(plan, party, k, room, moves = false).first else null
        val pouch = TobRoom.entries.take(room.ordinal + 1).reversed().firstNotNullOfOrNull { plan.pouch(TeamSetup.pouchKey(it), k)?.takeIf { p -> p.isNotEmpty() } } ?: plan.pouch(0, k)?.takeIf { it.isNotEmpty() }
        return gear to pouch
    }

    private fun kit(party: TobParty, k: Int, room: TobRoom): GearSetup? {
        val seat = party.group.seats[k]
        return TeamBoardHooks.kit(room, party.group.size, k, seat.role, seat.book)
    }


    private fun afterMoves(gear: GearSetup?, plan: TeamSetup, room: TobRoom, k: Int): GearSetup? {
        val moves = plan.moves.filter { it.room == room && (it.from == k || it.to == k) }
        if (moves.isEmpty() || gear == null && moves.none { it.to == k }) return gear
        val worn = (gear?.worn ?: List(GearSetup.WORN) { null }).toTypedArray()
        val pack = (gear?.pack ?: List(GearSetup.PACK) { null }).toTypedArray()
        for (m in moves) {
            if (m.from == k) TeamMoves.take(pack, worn, m.obj, m.count)
            if (m.to == k) TeamMoves.put(pack, InvObj(m.obj, m.count), stackable(m.obj))
        }
        return GearSetup(worn.toList(), pack.toList(), gear?.book ?: org.rsmod.api.combat.commons.magic.Spellbook.Standard)
    }

    /* ---- the team itself (shared with the party board) */

    fun serverTeam(party: TobParty, size: Int): TeamSetup = TeamSetup(TobGroup.standardRoles(size).map { TeamSeat(it, SeatBook.Standard, null) }, party.group.settings)

    fun teamName(size: Int, n: Int): String = "${SIZE_NAMES.getValue(size).replaceFirstChar(Char::titlecase)} team ${n + 1}"

    fun summary(team: TeamSetup): String = team.seats.joinToString(", ") { it.role.name }

    /** The team as it stands: each seat's role and book, the gear of whoever fills it (person or following bot), and the room plans. */
    fun capture(party: TobParty): TeamSetup {
        val following = ArrayDeque(raids.followers[party.leader].orEmpty())
        val plan = working(party)
        val seats =
            party.group.seats.mapIndexed { i, seat ->
                val wearer = if (seat.person != null) online(seat.person) else following.removeFirstOrNull()
                TeamSeat(seat.role, seat.book, plan.seats.getOrNull(i)?.gear ?: wearer?.let { GearSetup.capture(it, spellbooks.activeSpellbook(it)) })
            }
        return TeamSetup(seats, party.group.settings, plan.rooms, plan.moves, plan.pouches, plan.name, plan.desc, plan.kind)
    }

    fun loadTeam(player: Player, party: TobParty, team: TeamSetup, quiet: Boolean = false) {
        val old = party.group.seats
        party.group = party.group.copy(seats = team.seats.mapIndexed { i, s -> TobSeat(s.role, old.getOrNull(i)?.person, s.book) }, settings = team.settings)
        party.reseat()
        party.teamSetup = team
        regear(party)
        if (quiet) return
        for (name in party.members) online(name)?.mes("${player.displayName} loads a team setup: ${summary(team)}. Load Set from any seat at the gear rack.")
    }

    /** Gear up: the team's bot seats spawn by the leader in their kit and fall in behind them (replacing any already out). */
    fun gearUp(party: TobParty, leader: Player): String? {
        val spawn = raids.gearUp ?: return "Not available yet."
        dismiss(party.leader)
        if (party.group.bots.isEmpty()) return "Everyone's a person: there are no bots to gear up."
        val line = spawn(party.group, leader.coords) ?: return "There's no room for the bots right now."
        raids.followers[party.leader] = line
        return null
    }

    /** After the team changes, the bots following its leader are swapped for the new team's. */
    fun regear(party: TobParty) {
        if (party.leader !in raids.followers) return
        val leader = online(party.leader) ?: return dismiss(party.leader)
        gearUp(party, leader)?.let { leader.mes(it) }
    }

    fun dismiss(leader: String) {
        for (bot in raids.followers.remove(leader) ?: return) raids.bots?.remove(bot)
    }

    /**
     * Before [room] starts: each planned trade and drop. A bot hands its item over (into the taker's pack, or at their
     * feet when it's full) or drops it; a person is told what their plan has them do. [team] is in seat order.
     */
    fun runMoves(plan: TeamSetup?, room: TobRoom, team: List<Player>, isBot: (Player) -> Boolean, pickUp: (Player, InvObj) -> Unit = { _, _ -> }, drop: (Player, InvObj) -> Unit) {
        for (m in plan?.moves.orEmpty().filter { it.room == room }) {
            if (m.from == TeamMove.DROP) {
                val taker = team.getOrNull(m.to) ?: continue
                val item = InvObj(m.obj, m.count)
                if (!isBot(taker)) {
                    taker.mes("Your plan: pick up ${ServerCacheManager.getItem(m.obj)?.name ?: "item ${m.obj}"}.")
                    continue
                }
                pickUp(taker, item)
                val into = taker.inv.objs.copyOf()
                val rest = TeamMoves.put(into, item, stackable(item.id))
                write(taker.inv, into)
                if (rest != null) drop(taker, rest)
                continue
            }
            val giver = team.getOrNull(m.from) ?: continue
            val taker = if (m.to == TeamMove.DROP) null else team.getOrNull(m.to) ?: continue
            val name = ServerCacheManager.getItem(m.obj)?.name ?: "item ${m.obj}"
            if (!isBot(giver)) {
                giver.mes(if (taker == null) "Your plan: drop $name at the start." else "Your plan: give $name to Player ${m.to + 1}.")
                continue
            }
            val pack = giver.inv.objs.copyOf()
            val worn = giver.worn.objs.copyOf()
            val item = TeamMoves.take(pack, worn, m.obj, m.count) ?: continue
            write(giver.inv, pack)
            write(giver.worn, worn)
            giver.rebuildAppearance()
            if (taker == null) {
                drop(giver, item)
                continue
            }
            val into = taker.inv.objs.copyOf()
            val rest = TeamMoves.put(into, item, stackable(item.id))
            write(taker.inv, into)
            if (rest != null) drop(taker, rest)
            if (!isBot(taker)) taker.mes("Player ${m.from + 1} hands you $name.")
        }
    }

    private fun write(inv: Inventory, objs: Array<InvObj?>) {
        for (i in objs.indices) if (inv[i] != objs[i]) inv[i] = objs[i]
    }

    companion object {
        const val BOARD_IF = "interface.tob_board"
        const val HEADER = "component.tob_board:header"
        const val TABS = "component.tob_board:tabs"
        const val SIDE = "component.tob_board:side"
        const val MAIN = "component.tob_board:main"
        const val FOOTER = "component.tob_board:footer"
        const val OVERLAY = "component.tob_board:overlay"
        const val SPLIT = "component.tob_board:split"
        val LAYERS = listOf(HEADER, TABS, SIDE, MAIN, FOOTER, OVERLAY)
        val DRAGS = listOf(SIDE to MAIN, MAIN to MAIN, MAIN to SIDE)

        /** Where [obj] sits in the quick list (with nothing searched). */
        fun quickIndex(obj: Int): Int = QUICK_IDS + quickLists().flatMap { it.second }.indexOfFirst { it == obj }

        /** The quick list: the supply chest's tabs, each item where the chest has it (its grid is 10 across). */
        fun quickLists(): List<Pair<String, List<Int>>> =
            org.rsmod.content.raids.tob.bloat.SupplyCatalog.Tab.entries.map { tab -> tab.label to org.rsmod.content.raids.tob.bloat.SupplyCatalog.items(tab).map { it.id } }
        private const val OPEN = "clientscript.tob_board_open"
        private const val BAR = "clientscript.tob_board_bar"
        private const val PARTY = "clientscript.tob_board_party"
        private const val TOTALS_SCRIPT = "clientscript.tob_board_totals"
        private const val LIBRARY = "clientscript.tob_board_library"
        private const val SEATS = "clientscript.tob_board_seats"
        private const val PROC = "clientscript.tob_board_proc"
        private const val BOARD_INV = "inv.tob_board"
        private const val STATE = "varp.tob_board"

        // the draw scripts' subcomponent ids (see each script)
        private const val BAR_SUBS = 100
        private const val ITEM_IDS_STEP = 5

        /** toplevel_mainmodal_open's transparency that has toplevel_resize size the main modal to the whole game area. */
        private const val FULL_MODAL = -3
        private const val STONE = 0
        private const val TEXT = 1
        private const val LINK = 2
        private const val FIELD = 3
        private const val ORANGE = 0xff981f
        private const val YELLOW = 0xffff00
        private const val WHITE = 0xffffff
        private const val GREEN = 0x00ff00
        private const val RED = 0xff0000
        private const val GREY = 0x9f9f9f
        private const val CYAN = 0x00ffff
        private const val STONE_BG = 0x4a4036
        private const val TAB_ON = 0x5a4d40

        /** Build Team's tabs: Entry, going into each room (1 to 6), coming out of Maiden to Xarpus (7 to 11). */
        private const val GEAR_STAGES = 12
        private const val SIDE_SUBS = 180
        private const val SIDE_EXTRA = 300
        private const val SEARCH_MAX = 40
        private const val MAIN_SUBS = 6000
        private const val OVERLAY_SUBS = 1000
        const val SEAT_IDS = 200
        const val WELL_IDS = 57
        const val ITEM_IDS = 103
        const val QUICK_IDS = 20
        const val SEAT_SLOTS = 46
        private val BOOK_IDS = 149..150
        private val KIND_IDS = 151..155
        private val REMOVE_IDS = 157..161
        private const val SEARCH_ID = 412
        private const val FLOOR_MAX = 30
        private const val LOG_AT = 260
        private const val LOG_ROWS = 19
        private const val LOG_IDS = 200
        private const val LOG_STRIDE = 10
        private const val LOG_UNDO = 9
        private const val LOST_AT = 300
        private const val LOST_STRIDE = 18
        private const val LOST_MAX = 8
        private const val COMING_OUT = 7
        private const val POUCH_AT = 42
        private const val POUCH = 4
        private const val QUICK_AT = 230
        private const val TOTALS_AT = 390
        private const val TOTALS = 60
        const val LIB_IDS = 30
        private const val ICONS = 5
        const val PROC_IDS = 1100
        private const val SETTING_AT = 5
        private const val SETTING_IDS = 35
        const val CHIP_IDS = 100
        const val PHASE_IDS = 210
        const val CHIP_STRIDE = 20
        const val CHIP_LABEL = 3
        const val CHIP_TARGET = 4
        const val CHIP_DIST = 9
        const val CHIP_DELETE = 14
        const val PICK_STRIDE = 6
        private val SPEC_COST = mapOf('m' to 50, 'r' to 50, 'z' to 75, 'c' to 50, 'd' to 50, 'g' to 50, 'l' to 30)
        const val ADD_ID = 200
        const val PICK_OPTIONS = 100
        private const val CANCEL_ID = 900
        private const val PICK_ICONS = 300
        const val CARD_IDS = 60
        const val CARD_BUTTON = 40
        const val PEOPLE_STRIDE = 6
        private const val MAX_CHIPS = 10
        private const val NAME_MAX = 30
        private const val DESC_MAX = 60
        private const val OVERWRITE = 1
        private const val DELETE = 2

        val SIZE_NAMES = mapOf(1 to "solo", 2 to "duo", 3 to "trio", 4 to "four", 5 to "five")
        private val SIZE_LABELS = mapOf(1 to "Solo", 2 to "Duo", 3 to "Trio", 4 to "4s", 5 to "5s")
        private val SERVER_TEAMS = listOf("Server team: trio" to 3, "Server team: four" to 4)
        private val TEAM_TABS = listOf("All", "Solo", "Duo", "Trio", "4s", "5s")
        private val STAR_IDS = 2..6
        private const val KIND_ID = 10
        private val GEAR_TABS = listOf("Entry", "Maiden", "Bloat", "Nylocas", "Sotetseg", "Xarpus", "Verzik")
        private val ORBS = listOf(0x3fbf3f, 0x3f7fff, 0xffdf3f, 0xff5f5f, 0xbf5fff)
        private val SPEC_LETTERS = setOf('m', 'r', 'z', 'c', 'd', 'u', 'g', 'l')

        /** Each attack's picture (a plan line's letter). */
        private val ATTACK_ICONS =
            linkedMapOf(
                't' to "obj.twisted_bow", 'a' to "obj.twisted_bow", 'x' to "obj.ascension_crossbows", 'r' to "obj.tonalztics_of_ralos_charged",
                'z' to "obj.zaryte_xbow", 'b' to "obj.toxic_blowpipe_loaded", 'm' to "obj.elder_maul", 's' to "obj.scythe_of_vitur",
                'c' to "obj.dragon_claws", 'd' to "obj.dinhs_bulwark", 'u' to "obj.4dosesurge", 'h' to "obj.chinchompa_black",
                'g' to "obj.bgs", 'l' to "obj.crystal_halberd",
            )

    }
}
