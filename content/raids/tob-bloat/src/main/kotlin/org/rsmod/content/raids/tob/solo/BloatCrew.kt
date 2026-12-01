package org.rsmod.content.raids.tob.solo

import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.util.Wearpos
import java.util.PriorityQueue
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.content.raids.tob.bloat.BloatRoom
import org.rsmod.content.raids.tob.bloat.BloatRules
import org.rsmod.content.raids.tob.bloat.RaidBots
import org.rsmod.game.entity.Player
import org.rsmod.map.CoordGrid

/**
 * Bot teammates for Bloat, playing a [BloatProcedure] as the fastest Blert teams do (the plan and the choices are the
 * offline sim's, `tools/bloat-sim`). They go in when he walks past the gates the way the plan says, each through its
 * gate on its tick; stallers swing in salve, put a phoenix necklace on and Humidify, so his flies' hits bunch onto one
 * necklace; non-stallers keep theirs on and path round the tank out of his sight to the tile they'll swing from next.
 * Everyone steps off a tile a hand is about to land on. They act only by clicking, so the game's own combat, stalls and
 * necklaces decide what happens.
 */
class BloatCrew(
    override val room: BloatSolo,
    private val members: List<Pair<Player, BloatProcedure.Seat>>,
    private val bots: RaidBots,
    private val plan: BloatProcedure,
    private val roles: Map<Player, BloatLibrary.Room> = emptyMap(),
) : BotCrew {
    /** A bot; with a [role] (a player's saved part of a room, [BloatProcedures]) it follows that alone, on its own [own]. */
    private class Bot(val player: Player, val seat: BloatProcedure.Seat, val role: BloatLibrary.Room?) {
        var own: Follow? = null
        var insideTicks = 0
        var followedTicks = 0
        var asked: Pair<Int, Int>? = null
        var onTile = 0
        var askedTicks = 0
        var roleSwings = 0
        var swings = 0
        var rejoins = 0
        var dodges = 0
        var nextAttack = 0
        var lastSwing = -1
        var stallCast = -1
        var castAt = -1
        var gateClicked = false
        var downSpecs: Map<Int, String> = emptyMap()
        var minHp = Int.MAX_VALUE
    }

    private val team = members.map { (p, s) -> Bot(p, s, roles[p]) }
    private val plain = team.filter { it.role == null }
    private var killedAt = -1
    private var leaderClicked = false
    private var flip: Boolean? = null
    private val library = BloatLibrary.forTeam(members.size)
    private var follow: Follow? = null

    /** The room bots are copying: its tick for ours is [offset] on, turned by [turn] then moved by [shift], a player per bot. */
    private class Follow(
        val room: BloatLibrary.Room,
        val turn: BloatLibrary.Turn,
        val offset: Int,
        val seats: Map<Bot, BloatLibrary.Player>,
        val shift: Pair<Int, Int> = 0 to 0,
    ) {
        fun place(c: Pair<Int, Int>): Pair<Int, Int> = turn.tile(c).let { (x, y) -> x + shift.first to y + shift.second }

        fun bloat(c: Pair<Int, Int>): Pair<Int, Int> = turn.sw(c).let { (x, y) -> x + shift.first to y + shift.second }
    }

    /** What one bot copies this tick from the room it's following. */
    private inner class Copy(val f: Follow, val rec: BloatLibrary.Player) {
        fun tile(t: Int): Pair<Int, Int>? =
            rec.track[t + f.offset]?.takeIf { it.first in BloatRules.ROOM_MIN..BloatRules.ROOM_MAX }?.let { f.place(it) }
                ?.takeIf { (x, y) -> BloatRules.inRoom(x, y) && !BloatRules.inTank(x, y) }

        fun next(after: Int): Int = rec.acts.keys.filter { it - f.offset > after && f.room.downAt(it) == null }.minOrNull()?.minus(f.offset) ?: Int.MAX_VALUE

        fun weapon(t: Int): String = rec.acts[t + f.offset]?.takeIf { it in WEAPONS } ?: SCYTHE

        fun castsAt(t: Int): Boolean = t + f.offset in rec.casts
    }
    private var rowsSet = false

    private val bloat: BloatRoom
        get() = room.room

    override fun starts(): List<CoordGrid> =
        members.mapIndexed { i, (_, seat) ->
            val y = GATE_ROWS[i % GATE_ROWS.size]
            real(if (seat.gateWest) WEST_WAIT else EAST_WAIT, y)
        }

    override val walksIn: Boolean
        get() = true

    override val keepsHp: Boolean
        get() = true

    override fun prepare(bot: Player) {
        VarPlayerIntMapSetter.set(bot, "varbit.spellbook", LUNARS)
        for (rune in LUNAR_RUNES) {
            val id = rune.asRSCM(RSCMType.OBJ)
            val slot = (0 until bot.inv.size).firstOrNull { bot.inv[it]?.id == id } ?: continue
            bot.inv[slot] = org.rsmod.game.inv.InvObj(rune, RUNES)
        }
    }

    override fun doneAt(): Int = killedAt

    override fun summary(): String {
        val low = team.minOf { it.minHp }
        return "Bloat ${if (killedAt >= 0) "killed at room tick $killedAt (${raidTime(killedAt)})" else "alive"}, downs ${bloat.walks - if (bloat.mode == BloatRoom.Mode.Walk) 1 else 0}, lowest hp $low, pnecks used ${team.sumOf { pnecksUsed(it) }}" +
            team.filter { it.role != null }.joinToString("") {
                ", ${it.player.username} role: followed ${it.followedTicks}/${it.insideTicks} ticks, on its tile ${it.onTile}/${it.askedTicks}, " +
                    "swings on the role's ${it.roleSwings}/${it.swings}, rejoins ${it.rejoins}, hand dodges ${it.dodges}"
            }
    }

    /**
     * Before the room starts: once he's a few ticks from the plan's tile heading the plan's way, everyone lines up on the
     * row they come through the gate by (mirrored if he's on the other side), and the first in clicks its gate as he
     * comes to the tile.
     */
    override fun enter(): Boolean {
        if (room.t >= 0 || leaderClicked) return room.t < 0
        if (!rowsSet) {
            val k = (1..LINE_UP).firstOrNull { entryAt(it) }
            if (k != null) {
                val side = bloat.ahead(k).second >= MID
                flip = plan.bloatTrack[0]?.let { (it.second >= MID) != side } ?: false
                for (b in team) {
                    val row = gateRow(b) ?: continue
                    walk(b, (if (b.seat.gateWest) WEST_WAIT else EAST_WAIT) to row)
                }
                rowsSet = true
            }
        }
        if (!entryAt(1)) return true
        val first = team.firstOrNull { it.seat.enter == 0 } ?: team.first()
        clickGate(first)
        leaderClicked = true
        return true
    }

    private fun entryAt(k: Int): Boolean {
        val (x, y) = bloat.ahead(k)
        val east = (y == BloatRules.ROOM_MIN && bloat.heading == 1) || (y == SOUTH_NORTH_MAX && bloat.heading == -1)
        return x == plan.entryX && (y == BloatRules.ROOM_MIN || y == SOUTH_NORTH_MAX) && east == plan.east
    }

    private fun gateRow(b: Bot): Int? {
        val first = b.seat.track.entries.sortedBy { it.key }.firstOrNull { it.value.first in BloatRules.ROOM_MIN..BloatRules.ROOM_MAX } ?: return null
        val y = if (flip == true) MIRROR_TILE - first.value.second else first.value.second
        return y.coerceIn(GATE_ROWS.first(), GATE_ROWS.last())
    }

    override fun tick() {
        val t = bloat.t
        if (killedAt < 0 && (!room.boss.isSlotAssigned || room.boss.hitpoints <= 0)) killedAt = room.t
        if (killedAt >= 0) return
        val (bx, by) = bloat.sw
        val down = bloat.down
        val landing = HashMap<Int, HashSet<Pair<Int, Int>>>()
        for ((at, tiles) in bloat.falling) landing.getOrPut(at) { HashSet() }.addAll(tiles)
        val stallers = team.filter { it.seat.stall && inside(it) }.map { local(it) }
        if (flip == null && t >= 0) flip = plan.bloatTrack[0]?.let { (it.second >= MID) != (by >= MID) } ?: false
        if (follow == null && t == 0 && plain.isNotEmpty()) follow = start()
        follow = follow?.takeIf { synced(it, t, bx, by, down) } ?: if (down == null && t > 0 && plain.isNotEmpty() && team.none { outside(it) }) find(t, bx, by) else null
        for (b in team) {
            if (b.role == null) continue
            val had = b.own
            b.own = had?.takeIf { synced(it, t, bx, by, down) } ?: if (inside(b)) ownFollow(b, t, bx, by, down) else null
            if (had != null && b.own !== had && b.own != null) b.rejoins++
        }
        for (b in team) {
            val p = b.player
            if (!p.isSlotAssigned || p.hitpoints <= 0) continue
            b.minHp = minOf(b.minHp, p.hitpoints)
            val (x, y) = local(b)
            if (x >= GATE_EAST || x <= GATE_WEST) {
                if (t >= b.seat.enter && !b.gateClicked) clickGate(b)
                continue
            }
            if (p.vars[PROTECT_MISSILES] != 1) bots.pray(p, PROTECT_MISSILES)
            if (p.isDelayed) continue
            val copy = if (b.role != null) b.own?.let { Copy(it, it.seats.getValue(b)) } else follow?.let { f -> f.seats[b]?.let { Copy(f, it) } }
            b.insideTicks++
            if (copy != null) b.followedTicks++
            b.asked?.let { want ->
                b.askedTicks++
                if (want == x to y) b.onTile++
            }
            b.asked = copy?.tile(t)
            act(b, t, x to y, bx, by, down, landing, stallers, copy)
        }
    }

    private fun act(b: Bot, t: Int, pos: Pair<Int, Int>, bx: Int, by: Int, down: Int?, landing: Map<Int, Set<Pair<Int, Int>>>, stallers: List<Pair<Int, Int>>, copy: Copy?) {
        val seat = b.seat
        val track = copy?.tile(t)
        val p = b.player
        val inDown = down != null
        val k = if (inDown) DOWN_TICKS - 1 - down!! else -1
        if (inDown && k == 0) {
            val n = bloat.walks
            b.downSpecs = b.own?.let { roleDownSpecs(it) } ?: seat.downSpecs.filter { it.down == null || it.down == n }.associate { it.at to it.weapon }
        }
        val rewalk = !inDown && bloat.walks > 1
        val next =
            when {
                inDown -> null
                copy != null -> copy.next(b.lastSwing)
                rewalk && !seat.rewalkAttack -> null
                team.size < ON_COOLDOWN -> seat.walkSwings?.takeIf { bloat.walks == 1 }?.let { s -> s.filter { it > b.lastSwing }.minOrNull() ?: Int.MAX_VALUE }
                else -> maxOf(b.nextAttack, seat.firstSwing)
            }
        val ready = t >= b.nextAttack
        var weapon: String? =
            when {
                inDown -> if (ready) b.downSpecs[k] ?: SCYTHE else null
                copy != null -> if (ready && next != null && next <= t) copy.weapon(next) else null
                t in seat.walkSpecs && ready -> seat.walkSpecs.getValue(t)
                ready && t >= seat.firstSwing && !(rewalk && !seat.rewalkAttack) && (next == null || next <= t) -> SCYTHE
                else -> null
            }
        if (inDown && b.downSpecs[k] != null && !ready) b.downSpecs = b.downSpecs - k + ((k + 1) to b.downSpecs.getValue(k))
        if (weapon != null && weapon != SCYTHE && !carries(p, weapon)) weapon = SCYTHE
        if (weapon != null && weapon != SCYTHE && energy(p) < SPEC_COST.getValue(weapon)) weapon = if (inDown || t >= seat.firstSwing) SCYTHE else null

        val stomp = inDown && k in BloatRules.STOMP_HIT - 1 - STOMP_LEAD until BloatRules.STOMP_HIT &&
            bloat.npc.hitpoints > STOMP_FINISH * team.count { inside(it) && it.player.hitpoints > 0 }
        if (stomp) weapon = null
        var hiding = (t < seat.firstSwing && !inDown) || (rewalk && !seat.rewalkAttack) || (next != null && next - t > 4 && t >= b.nextAttack - 1)
        val soon = landing.filterKeys { it in t + 1..t + 3 }.values.flatten().toSet()
        val hold = if (seat.stall && !inDown) STALL_LOCK + 2 else 1
        val danger = landing.filterKeys { it in t + 1..t + hold }.values.flatten().toSet()
        val firstAct = (listOf(seat.firstSwing) + seat.walkSpecs.keys.filter { it >= t }).min()
        val others = team.filter { it !== b && inside(it) && it.player.hitpoints > 0 }.map { local(it) }
        val target =
            when {
                stomp -> OUTER.filter { !BloatRules.rayClear(bx + 2, by + 2, it.first, it.second) && it !in soon }.minWithOrNull(compareBy({ steps(pos, it) }, { if (it in RING) 0 else 1 })) ?: pos
                track != null -> safeTrack(b, t, pos, track, landing, bx, by, copy!!).also { if (it != track) b.dodges++ }
                !inDown && t <= firstAct && firstAct - t <= 6 -> planTile(b, t, pos, landing, stallers, firstAct, "any", still = true)
                next != null && next < Int.MAX_VALUE && t >= seat.firstSwing && !inDown && (!seat.stall || t > b.stallCast + STALL_LOCK) && t < next -> {
                    hiding = true
                    sneak(b, t, next, pos, landing, stallers, others)
                }
                hiding -> hideTile(b, pos, soon, if (next == null) 5 else minOf(next - t, 8), stallers)
                !seat.stall && !inDown -> planTile(b, t, pos, landing, stallers, maxOf(b.nextAttack, t), "front")
                else -> goalTile(pos, bx, by, danger, if (seat.stall || inDown) null else stallers)
            }
        val moving = stomp || track != null || hiding || !seat.stall || inDown || t < seat.firstSwing || t >= b.nextAttack
        val swinging = weapon != null && inReach(pos, bx, by) || weapon != null && moving && inReach(step(pos, target, landing[t + 1].orEmpty(), bx, by), bx, by)
        if (swinging) {
            b.swings++
            if (copy != null && (inDown || copy.next(b.lastSwing) == t)) b.roleSwings++
            val handInLock = landing.any { (at, tiles) -> at in t + 1..t + 1 + STALL_LOCK && pos in tiles }
            swing(b, weapon!!, t, inDown, !handInLock && (copy?.castsAt(t + 1) ?: (team.size >= ON_COOLDOWN || seat.walkStalls == null || t in seat.walkStalls)))
        } else {
            if (track != null) walk(b, target)
            else if (moving && target != pos) walk(b, step(pos, target, landing[t + 1].orEmpty(), bx, by))
            else if (pos in landing[t + 1].orEmpty()) walk(b, step(pos, pos, landing[t + 1].orEmpty(), bx, by))
            if (pnecks(p) > 0 && !worn(p, PNECK)) equip(p, PNECK)
        }
        if (b.castAt >= 0 && t >= b.castAt + STALL_LOCK && p.inv.any { it?.id == VIAL_WATER.asRSCM(dev.openrune.rscm.RSCMType.OBJ) }) bots.useItem(p, VIAL_WATER.asRSCM(dev.openrune.rscm.RSCMType.OBJ), EMPTY_OP)
        if (t == b.stallCast && landing.any { (at, tiles) -> at in t..t + STALL_LOCK && pos in tiles }) b.stallCast = -1
        if (t == b.stallCast) {
            bots.spell(p, HUMIDIFY)
            walk(b, pos)
            b.castAt = t
        }
    }

    private fun swing(b: Bot, weapon: String, t: Int, inDown: Boolean, stallAfter: Boolean) {
        val p = b.player
        val salve = inDown || pnecks(p) == 0 || (b.seat.salve && p.hitpoints >= SAFE_SALVE_HP)
        equip(p, if (salve) SALVE else PNECK)
        equip(p, WEAPONS.getValue(weapon), Wearpos.RightHand.slot)
        if (weapon != SCYTHE) bots.spec(p)
        bots.attack(p, room.boss)
        if (TRACE) println("bloatcrew t$t ${p.username} swings $weapon down ${bloat.down} at ${local(b)}")
        b.nextAttack = t + SPEED.getValue(weapon)
        b.lastSwing = t
        if (b.seat.stall && !inDown && stallAfter) b.stallCast = t + 1
    }

    /* ---- where to stand (the sim's choices) */

    private fun start(): Follow? {
        val room = library.rooms.firstOrNull { it.source == plan.source } ?: return null
        val seats = plain.mapNotNull { b -> room.players.firstOrNull { it.name == b.seat.name }?.let { b to it } }.toMap()
        return Follow(room, if (flip == true) BloatLibrary.Turn.FLIP_Y else BloatLibrary.Turn.NONE, 0, seats)
    }

    private fun synced(f: Follow, t: Int, bx: Int, by: Int, down: Int?): Boolean {
        val rec = f.room.bloat[t + f.offset] ?: return false
        return f.bloat(rec) == (bx to by) && (f.room.downAt(t + f.offset) != null) == (down != null)
    }

    /**
     * Where a bot with a role picks its role up again. Walking: a tick of the role where Bloat stands where ours does
     * and steps the same way, in any of the room's eight turns and on any walk (so a walk longer than the role's goes
     * round again from an earlier stretch), the role's player in the room then; of those, the one with the bot
     * nearest its tile and the role's next swing nearest the bot's own next one. Down: the role's down for this one
     * (else its last), at the same tick of it, turned to fit and moved to where ours went down.
     */
    private fun ownFollow(b: Bot, t: Int, bx: Int, by: Int, down: Int?): Follow? {
        val room = b.role ?: return null
        val rec = room.players.single()
        if (down != null) {
            val recDown = room.downs.getOrNull(bloat.walks - 1) ?: room.downs.lastOrNull() ?: return null
            val sw = room.bloat[recDown] ?: return null
            val k = DOWN_TICKS - 1 - down
            val turn = BloatLibrary.Turn.entries.minBy { cheb(it.sw(sw), bx to by) }
            val shift = turn.sw(sw).let { (x, y) -> bx - x to by - y }
            return Follow(room, turn, recDown + k - t, mapOf(b to rec), shift)
        }
        if (t <= 0) return null
        val next = bloat.ahead(1)
        val pos = local(b)
        var best: Follow? = null
        var bestCost = Int.MAX_VALUE
        for (turn in BloatLibrary.Turn.entries) {
            for ((at, sw) in room.bloat) {
                if (turn.sw(sw) != bx to by) continue
                val after = room.bloat[at + 1] ?: continue
                if (turn.sw(after) != next || room.downAt(at) != null || room.downAt(at + 1) != null) continue
                if (!room.bloat.containsKey(at + FOLLOW_MIN)) continue
                val tile = rec.track[at]?.takeIf { it.first in BloatRules.ROOM_MIN..BloatRules.ROOM_MAX } ?: continue
                val f = Follow(room, turn, at - t, mapOf(b to rec))
                val swing = Copy(f, rec).next(b.lastSwing)
                val timing = if (swing == Int.MAX_VALUE) ROLE else kotlin.math.abs(swing - maxOf(b.nextAttack, t))
                val cost = cheb(pos, turn.tile(tile)) + timing
                if (cost < bestCost) {
                    bestCost = cost
                    best = f
                }
            }
        }
        return best
    }

    /** The role's specs in its down, by tick of the down. */
    private fun roleDownSpecs(f: Follow): Map<Int, String> {
        val rec = f.seats.values.single()
        val start = f.room.downAt(bloat.t + f.offset) ?: return emptyMap()
        return rec.acts.filter { (at, w) -> at - start in 0 until DOWN_TICKS && w != SCYTHE && w in WEAPONS }.mapKeys { it.key - start }
    }

    /** A Blert room where he stands where ours does, stepping the same way on the same walk, with its players nearest ours. */
    private fun find(t: Int, bx: Int, by: Int): Follow? {
        val next = bloat.ahead(1)
        val walk = bloat.walks
        val live = plain.filter { it.player.isSlotAssigned && it.player.hitpoints > 0 }
        var best: Follow? = null
        var bestCost = Int.MAX_VALUE
        for (room in library.rooms) {
            if (room.players.size < live.size) continue
            for (turn in BloatLibrary.Turn.entries) {
                for ((at, sw) in room.bloat) {
                    if (turn.sw(sw) != bx to by) continue
                    val after = room.bloat[at + 1] ?: continue
                    if (turn.sw(after) != next || room.downAt(at) != null || room.downAt(at + 1) != null || room.walk(at) != walk) continue
                    if (!room.bloat.containsKey(at + FOLLOW_MIN)) continue
                    val (seats, cost) = seat(live, room, turn, at)
                    val total = cost + if (room === follow?.room) 0 else 1
                    if (total < bestCost) {
                        bestCost = total
                        best = Follow(room, turn, at - t, seats)
                    }
                }
            }
        }
        return best
    }

    private fun seat(live: List<Bot>, room: BloatLibrary.Room, turn: BloatLibrary.Turn, at: Int): Pair<Map<Bot, BloatLibrary.Player>, Int> {
        var best: List<BloatLibrary.Player> = emptyList()
        var bestCost = Int.MAX_VALUE
        fun cost(b: Bot, r: BloatLibrary.Player): Int {
            val tile = r.track[at]?.takeIf { it.first in BloatRules.ROOM_MIN..BloatRules.ROOM_MAX } ?: return MISSING
            return cheb(local(b), turn.tile(tile)) + if (r.stall != b.seat.stall) ROLE else 0
        }
        fun pick(i: Int, used: List<BloatLibrary.Player>, sum: Int) {
            if (sum >= bestCost) return
            if (i == live.size) {
                best = used
                bestCost = sum
                return
            }
            for (r in room.players) if (r !in used) pick(i + 1, used + r, sum + cost(live[i], r))
        }
        pick(0, emptyList(), 0)
        return live.zip(best).toMap() to bestCost
    }

    /** The recorded tile, unless a hand lands on it next tick, or during the stall about to start on it. */
    private fun safeTrack(b: Bot, t: Int, pos: Pair<Int, Int>, want: Pair<Int, Int>, landing: Map<Int, Set<Pair<Int, Int>>>, bx: Int, by: Int, copy: Copy): Pair<Int, Int> {
        val stallsSoon = b.seat.stall && bloat.down == null && (copy.castsAt(t + 1) || copy.castsAt(t + 2))
        val reach = if (stallsSoon) STALL_LOCK + 2 else 1
        val danger = landing.filterKeys { it in t + 2..t + 1 + reach }.values.flatten().toSet() + landing[t + 1].orEmpty()
        if (want !in danger) return want
        var near = OUTER.filter { maxOf(kotlin.math.abs(it.first - pos.first), kotlin.math.abs(it.second - pos.second)) <= 2 && it !in danger }
        if (stallsSoon) near = near.filter { inReach(it, bx, by) }.ifEmpty { near }
        return near.minWithOrNull(compareBy({ if (it in RING) 0 else 1 }, { maxOf(kotlin.math.abs(it.first - want.first), kotlin.math.abs(it.second - want.second)) })) ?: want
    }

    private fun planTile(b: Bot, t: Int, pos: Pair<Int, Int>, landing: Map<Int, Set<Pair<Int, Int>>>, stallers: List<Pair<Int, Int>>, ready: Int, side: String, still: Boolean = false): Pair<Int, Int> {
        val (fbx, fby) = bloat.ahead(ready - t)
        val (ax, ay) = bloat.ahead(ready - t + 1)
        val hx = ax - fbx
        val hy = ay - fby
        val (nbx, nby) = bloat.sw
        val stays = if (b.seat.stall && (b.seat.walkStalls == null || ready in b.seat.walkStalls)) STALL_LOCK + 2 else 1
        val hands = landing.filterKeys { it in ready..ready + stays }.values.flatten().toSet()
        val reach = 2 * (ready - t + 1)
        var best: Pair<Int, Int>? = null
        var bestCost: List<Int>? = null
        for (c in OUTER) {
            if (!inReach(c, fbx, fby) || under(c, fbx, fby)) continue
            if (cheb(c, pos) > reach) continue
            val d = steps(pos, c)
            if (d > reach) continue
            val seenNow = BloatRules.rayClear(nbx + 2, nby + 2, c.first, c.second)
            val bounce = stallers.any { BloatRules.rayClear(it.first, it.second, c.first, c.second) }
            var ahead = -((c.first - fbx - 2) * hx + (c.second - fby - 2) * hy)
            if (side == "back") ahead = -ahead else if (side == "any") ahead = 0
            val ring = if (c in RING) 0 else 1
            val hand = if (c in hands) 1 else 0
            val both = if (seenNow && bounce) 1 else 0
            val seen = if (seenNow) 1 else 0
            val cost = if (still) listOf(hand, ahead, d, ring, both, seen) else listOf(hand, ring, if (!b.seat.stall && bounce) 1 else 0, ahead, both, seen, d)
            if (bestCost == null || compare(cost, bestCost) < 0) {
                best = c
                bestCost = cost
            }
        }
        return best ?: goalTile(pos, nbx, nby, hands, stallers)
    }

    /**
     * Between swings: this tick's tile, within a run of here, that still makes the next swing's tile on time - out of
     * his sight, then out of sight of the stallers (or, for a staller, of any teammate he sees), then nearest the swing.
     * Stepping off a hand goes back away from him along the tank if that still makes the swing, else one tile out.
     */
    private fun sneak(b: Bot, t: Int, swingAt: Int, pos: Pair<Int, Int>, landing: Map<Int, Set<Pair<Int, Int>>>, stallers: List<Pair<Int, Int>>, others: List<Pair<Int, Int>>): Pair<Int, Int> {
        val (bx, by) = bloat.sw
        val idx = b.seat.walkSwings?.indexOf(swingAt) ?: -1
        val side = b.seat.walkSides.getOrNull(idx) ?: "front"
        val goal = planTile(b, t, pos, landing, stallers, swingAt, side)
        if (swingAt <= t) return goal
        val (nx, ny) = bloat.ahead(1)
        val seenBy = { c: Pair<Int, Int> -> BloatRules.rayClear(nx + 2, ny + 2, c.first, c.second) || BloatRules.rayClear(bx + 2, by + 2, c.first, c.second) }
        val exposed = others.filter(seenBy)
        val next = landing[t + 1].orEmpty()
        val budget = 2 * (swingAt - t)
        val seenSet = OUTER.filter { BloatRules.rayClear(bx + 2, by + 2, it.first, it.second) }.toSet()
        val near = OUTER.filter { cheb(it, pos) <= 2 && steps(pos, it) <= 2 }
        val lane = near.filter { (it in RING || it == goal) && it !in next }
        val away = { c: Pair<Int, Int> -> maxOf(kotlin.math.abs(c.first - nx - 2), kotlin.math.abs(c.second - ny - 2)) }
        if (pos in next) {
            val back = lane.filter { away(it) >= away(pos) && steps(it, goal) <= budget }
            if (back.isNotEmpty()) return back.minWith(compareBy({ if (BloatRules.rayClear(nx + 2, ny + 2, it.first, it.second)) 1 else 0 }, { -away(it) }, { steps(it, goal) }))
            val out = near.filter { it !in RING && it !in next && steps(pos, it) == 1 && steps(it, goal) <= budget }
            if (out.isNotEmpty()) return out.minBy { steps(it, goal) }
        }
        var best: Pair<Int, Int>? = null
        var bestCost: List<Int>? = null
        val watchers = if (b.seat.stall) exposed else stallers
        for (c in lane.ifEmpty { near }) {
            val hidden = route(c, goal, bx, by, seenSet).size - 1
            val toGoal = if (hidden <= budget) hidden else steps(c, goal)
            if (toGoal > budget) continue
            val seen = if (seenBy(c)) 1 else 0
            val bounce = if (watchers.any { BloatRules.rayClear(it.first, it.second, c.first, c.second) }) 1 else 0
            val hand = if (c in next) 1 else 0
            val long = if (hidden > budget) 1 else 0
            val cost = if (b.seat.stall) listOf(hand, seen, bounce, long, toGoal, cheb(c, pos)) else listOf(hand, bounce, seen, long, toGoal, cheb(c, pos))
            if (bestCost == null || compare(cost, bestCost) < 0) {
                best = c
                bestCost = cost
            }
        }
        return best ?: goal
    }

    private fun hideTile(b: Bot, pos: Pair<Int, Int>, danger: Set<Pair<Int, Int>>, lead: Int, stallers: List<Pair<Int, Int>>): Pair<Int, Int> {
        val (fx, fy) = bloat.ahead(lead)
        val (bx, by) = bloat.sw
        val (nx, ny) = bloat.ahead(1)
        val near = OUTER.filter { cheb(it, pos) <= 6 }.ifEmpty { OUTER }
        val flag = { v: Boolean -> if (v) 1 else 0 }
        return near.minWith(
            compareBy<Pair<Int, Int>>(
                { flag(it in danger) },
                { flag(it !in RING) },
                { flag(!b.seat.stall && stallers.any { a -> BloatRules.rayClear(a.first, a.second, it.first, it.second) }) },
                { flag(BloatRules.rayClear(bx + 2, by + 2, it.first, it.second) || BloatRules.rayClear(nx + 2, ny + 2, it.first, it.second)) },
                { flag(under(it, bx, by)) },
                { kotlin.math.abs(it.first - fx - 2) + kotlin.math.abs(it.second - fy - 2) },
            ),
        )
    }

    private fun cheb(a: Pair<Int, Int>, c: Pair<Int, Int>): Int = maxOf(kotlin.math.abs(a.first - c.first), kotlin.math.abs(a.second - c.second))

    private fun goalTile(pos: Pair<Int, Int>, bx: Int, by: Int, danger: Set<Pair<Int, Int>>, away: List<Pair<Int, Int>>?): Pair<Int, Int> {
        val cheb = { a: Pair<Int, Int>, c: Pair<Int, Int> -> maxOf(kotlin.math.abs(a.first - c.first), kotlin.math.abs(a.second - c.second)) }
        if (away != null && away.isNotEmpty()) {
            val cand = OUTER.filter { inReach(it, bx, by) && !under(it, bx, by) }
            val safe = cand.filter { it !in danger }.ifEmpty { cand }.ifEmpty { return pos }
            return safe.minWith(compareBy({ if (away.minOf { a -> cheb(a, it) } > 2) 0 else 1 }, { cheb(it, pos) }, { -away.minOf { a -> cheb(a, it) } }))
        }
        val cand = RING.filter { under(it, bx, by) || inReach(it, bx, by) }.ifEmpty { RING.toList() }
        val safe = cand.filter { it !in danger }.ifEmpty { cand }
        return safe.minWith(compareBy({ cheb(it, pos) }, { kotlin.math.abs(it.first - bx - 2) + kotlin.math.abs(it.second - by - 2) }))
    }

    /** Up to 2 tiles along the route, ending the tick off any tile a hand lands on next tick. */
    private fun step(pos: Pair<Int, Int>, goal: Pair<Int, Int>, landingNext: Set<Pair<Int, Int>>, bx: Int, by: Int): Pair<Int, Int> {
        val path = route(pos, goal, bx, by, OUTER.filter { BloatRules.rayClear(bx + 2, by + 2, it.first, it.second) }.toSet())
        var next = path[minOf(2, path.size - 1)]
        if (path.size > 2 && path[1] !in landingNext && next in landingNext) next = path[1]
        if (next !in landingNext) return next
        val opts = (pos.first - 2..pos.first + 2).flatMap { x -> (pos.second - 2..pos.second + 2).map { x to it } }
            .filter { (x, y) -> x in BloatRules.ROOM_MIN..BloatRules.ROOM_MAX && y in BloatRules.ROOM_MIN..BloatRules.ROOM_MAX && !BloatRules.inTank(x, y) && (x to y) !in landingNext }
        return opts.minByOrNull { maxOf(kotlin.math.abs(it.first - goal.first), kotlin.math.abs(it.second - goal.second)) } ?: next
    }

    /** Tiles from [from] to [to] round the tank (8-way, corners not cut); tiles under him or in [avoid] cost more, off the lane a little. */
    private fun route(from: Pair<Int, Int>, to: Pair<Int, Int>, bx: Int, by: Int, avoid: Set<Pair<Int, Int>>): List<Pair<Int, Int>> {
        if (from == to) return listOf(from)
        val best = HashMap<Pair<Int, Int>, Double>()
        val prev = HashMap<Pair<Int, Int>, Pair<Int, Int>>()
        val queue = PriorityQueue<Pair<Double, Pair<Int, Int>>>(compareBy { it.first })
        best[from] = 0.0
        queue += 0.0 to from
        while (queue.isNotEmpty()) {
            val (c, cur) = queue.poll()
            if (cur == to) break
            if (c > best.getValue(cur)) continue
            for (dx in -1..1) for (dy in -1..1) {
                if (dx == 0 && dy == 0) continue
                val n = (cur.first + dx) to (cur.second + dy)
                if (n.first !in BloatRules.ROOM_MIN..BloatRules.ROOM_MAX || n.second !in BloatRules.ROOM_MIN..BloatRules.ROOM_MAX || BloatRules.inTank(n.first, n.second)) continue
                if (dx != 0 && dy != 0 && (BloatRules.inTank(cur.first + dx, cur.second) || BloatRules.inTank(cur.first, cur.second + dy))) continue
                val w = 1.0 + (if (under(n, bx, by)) 5.0 else 0.0) + (if (n in avoid) 6.0 else 0.0) + (if (n in RING) 0.0 else 4.0)
                if (c + w < (best[n] ?: Double.MAX_VALUE)) {
                    best[n] = c + w
                    prev[n] = cur
                    queue += (c + w) to n
                }
            }
        }
        if (to !in prev) return listOf(from, to)
        val path = arrayListOf(to)
        while (path.last() != from) path += prev.getValue(path.last())
        return path.asReversed()
    }

    /** Fewest steps from [from] to [to] round the tank (8-way, corners not cut). */
    private fun steps(from: Pair<Int, Int>, to: Pair<Int, Int>): Int {
        if (from == to) return 0
        val dist = hashMapOf(from to 0)
        val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (dx in -1..1) for (dy in -1..1) {
                if (dx == 0 && dy == 0) continue
                val n = (cur.first + dx) to (cur.second + dy)
                if (n in dist || n.first !in BloatRules.ROOM_MIN..BloatRules.ROOM_MAX || n.second !in BloatRules.ROOM_MIN..BloatRules.ROOM_MAX || BloatRules.inTank(n.first, n.second)) continue
                if (dx != 0 && dy != 0 && (BloatRules.inTank(cur.first + dx, cur.second) || BloatRules.inTank(cur.first, cur.second + dy))) continue
                dist[n] = dist.getValue(cur) + 1
                if (n == to) return dist.getValue(n)
                queue += n
            }
        }
        return Int.MAX_VALUE
    }

    /* ---- clicks and state */

    private fun clickGate(b: Bot) {
        val here = room.real(b.player.coords)
        val (tile, gate) = room.findLocs(SoloRaidScript.BARRIER).minByOrNull { (at, _) -> kotlin.math.abs(at.x - here.x) + kotlin.math.abs(at.z - here.z) } ?: return
        bots.opLoc(b.player, gate.id, room.at(tile))
        b.gateClicked = true
    }

    private fun walk(b: Bot, to: Pair<Int, Int>) = bots.walk(b.player, room.at(real(to.first, to.second)))

    private fun equip(p: Player, obj: String, slot: Int = Wearpos.Front.slot) {
        val id = obj.asRSCM(RSCMType.OBJ)
        if (p.worn[slot]?.id == id) return
        bots.equip(p, slot, id)
    }

    private fun worn(p: Player, obj: String): Boolean = p.worn[Wearpos.Front.slot]?.id == obj.asRSCM(RSCMType.OBJ)

    private fun pnecks(p: Player): Int {
        val id = PNECK.asRSCM(RSCMType.OBJ)
        return (0 until p.inv.size).count { p.inv[it]?.id == id } + if (p.worn[Wearpos.Front.slot]?.id == id) 1 else 0
    }

    private fun carries(p: Player, weapon: String): Boolean {
        val id = WEAPONS.getValue(weapon).asRSCM(RSCMType.OBJ)
        return p.worn[Wearpos.RightHand.slot]?.id == id || (0 until p.inv.size).any { p.inv[it]?.id == id }
    }

    private fun pnecksUsed(b: Bot): Int = (b.seat.necks - pnecks(b.player)).coerceAtLeast(0)

    private fun energy(p: Player): Int = p.vars["varp.sa_energy"] / 10

    private fun outside(b: Bot): Boolean = b.player.isSlotAssigned && b.player.hitpoints > 0 && local(b).first.let { it >= GATE_EAST || it <= GATE_WEST }

    private fun inside(b: Bot): Boolean = local(b).let { (x, y) -> BloatRules.inRoom(x, y) }

    private fun local(b: Bot): Pair<Int, Int> = room.real(b.player.coords).let { (it.x - BloatRules.ROOM_X) to (it.z - BloatRules.ROOM_Y) }

    private fun real(x: Int, y: Int): CoordGrid = CoordGrid(BloatRules.ROOM_X + x, BloatRules.ROOM_Y + y, 0)

    private fun compare(a: List<Int>, b: List<Int>): Int {
        for (i in a.indices) if (a[i] != b[i]) return a[i].compareTo(b[i])
        return 0
    }

    companion object {
        fun under(c: Pair<Int, Int>, bx: Int, by: Int): Boolean = c.first in bx..bx + 4 && c.second in by..by + 4

        /** Melee reach: under his inner edge or beside his 5x5 (not diagonal to a corner). */
        fun inReach(c: Pair<Int, Int>, bx: Int, by: Int): Boolean {
            val (x, y) = c
            if (under(c, bx, by)) return true
            return (x in bx..bx + 4 && (y == by - 1 || y == by + 5)) || (y in by..by + 4 && (x == bx - 1 || x == bx + 5))
        }

        /** The bots' kit for Bloat (the Blert top teams': scythe, salve, pnecks, Lunars to Humidify). */
        val GEAR: List<Pair<Int, String>> =
            listOf(
                Wearpos.Hat.slot to "obj.torva_helm",
                Wearpos.Back.slot to "obj.infernal_cape",
                Wearpos.Front.slot to SALVE,
                Wearpos.RightHand.slot to SCYTHE_OBJ,
                Wearpos.Torso.slot to "obj.torva_chest",
                Wearpos.Legs.slot to "obj.torva_legs",
                Wearpos.Hands.slot to "obj.ferocious_gloves",
                Wearpos.Feet.slot to "obj.primordial_boots",
                Wearpos.Ring.slot to "obj.ultor_ring",
            )

        fun pack(seat: BloatProcedure.Seat, role: BloatLibrary.Room? = null): List<String> {
            val roleSpecs = role?.players?.single()?.acts?.values?.filter { it != SCYTHE && it in WEAPONS }.orEmpty()
            val specs = (seat.walkSpecs.values + seat.downSpecs.map { it.weapon } + roleSpecs).distinct().map { WEAPONS.getValue(it) }
            return specs + List(seat.necks) { PNECK } + List(VIALS) { VIAL } + LUNAR_RUNES
        }

        private val RING: Set<Pair<Int, Int>> = (12..19).flatMap { x -> (12..19).map { x to it } }.filter { !BloatRules.inTank(it.first, it.second) }.toSet()
        private val OUTER: List<Pair<Int, Int>> = (8..23).flatMap { x -> (8..23).map { x to it } }.filter { !BloatRules.inTank(it.first, it.second) }

        private const val SCYTHE = "SCYTHE"
        private const val SCYTHE_OBJ = "obj.scythe_of_vitur"
        private const val SALVE = "obj.nzone_salve_amulet_e"
        private const val PNECK = "obj.jewl_necklace_of_phoenix"
        private const val VIAL = "obj.vial_empty"
        private const val VIAL_WATER = "obj.vial_water"
        private const val HUMIDIFY = "component.magic_spellbook:humidify"
        private val LUNAR_RUNES = listOf("obj.astralrune", "obj.waterrune", "obj.firerune")
        private val WEAPONS = mapOf(SCYTHE to SCYTHE_OBJ, "CLAW_SPEC" to "obj.dragon_claws", "BGS_SPEC" to "obj.bgs", "CHALLY_SPEC" to "obj.crystal_halberd")
        private val SPEED = mapOf(SCYTHE to 5, "CLAW_SPEC" to 4, "BGS_SPEC" to 6, "CHALLY_SPEC" to 7)
        private val SPEC_COST = mapOf("CLAW_SPEC" to 50, "BGS_SPEC" to 50, "CHALLY_SPEC" to 30)
        private const val VIALS = 1
        private const val STALL_LOCK = 3
        private const val EMPTY_OP = 4
        private const val RUNES = 1000
        private val TRACE = System.getenv("TOB_TRIO_TRACE") != null
        private const val LUNARS = 2
        private const val DOWN_TICKS = BloatRules.DOWN_TICKS
        private const val SAFE_SALVE_HP = 35
        private const val SOUTH_NORTH_MAX = 19
        private const val MID = 14
        private const val STOMP_LEAD = 2
        private const val STOMP_FINISH = 60
        private const val ON_COOLDOWN = 3
        private const val PROTECT_MISSILES = "varbit.prayer_protectfrommissiles"
        private const val FOLLOW_MIN = 3
        private const val ROLE = 20
        private const val MISSING = 30
        private const val LINE_UP = 8
        private const val MIRROR_TILE = 31
        private const val GATE_EAST = 24
        private const val GATE_WEST = 7
        private const val EAST_WAIT = 25
        private const val WEST_WAIT = 6
        private val GATE_ROWS = listOf(14, 15, 16, 17)
    }
}
