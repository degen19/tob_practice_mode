package org.rsmod.content.raids.tob.solo

import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import dev.openrune.types.MoveRestrict
import dev.openrune.types.aconverted.SpotanimType
import kotlin.math.abs
import kotlin.math.max
import org.rsmod.api.instances.InstanceSession
import org.rsmod.api.npc.heal
import org.rsmod.api.npc.plugin.assignCombatXpMultiplier
import org.rsmod.api.player.clearInteractionRoute
import org.rsmod.api.player.combatClearQueue
import org.rsmod.api.player.hit.queueHit
import org.rsmod.api.player.righthand
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stat.baseHitpointsLvl
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.player.stat.stat
import org.rsmod.api.player.stat.statBase
import org.rsmod.api.player.stat.statRestore
import org.rsmod.api.player.vars.intVarp
import org.rsmod.game.entity.Npc
import org.rsmod.api.table.TobXpBonusRow
import org.rsmod.game.entity.Player
import org.rsmod.game.hit.Hit
import org.rsmod.game.hit.HitType
import org.rsmod.game.loc.LocAngle
import org.rsmod.game.loc.LocInfo
import org.rsmod.game.loc.LocShape
import org.rsmod.game.movement.MoveSpeed
import org.rsmod.game.proj.ProjAnim
import org.rsmod.map.CoordGrid

/**
 * One room of a solo raid: a private copy of the room's map, the NPCs it spawns and the locs it puts down, and its clock.
 * [t] is -1 until the player passes the entry barrier (the game's room timer starts then) and counts up a tick at a time.
 *
 * Coordinates are the real game's ([at] turns a real tile into this copy's tile, [real] the other way), so the room's
 * code reads like the map.
 */
abstract class SoloRoom(val id: TobRoom, val owner: Player, val session: InstanceSession, val d: SoloDeps, private val origin: CoordGrid, private val copyBase: CoordGrid) {
    var t = -1
        protected set

    protected val logger = com.github.michaelbull.logging.InlineLogger()

    /** The map clock when the room was built (the arrival teleport lands a couple of ticks later). */
    val builtAt: Int = d.mapClock.cycle

    /** The boss is dead: the way on is open. */
    var cleared = false
        protected set

    protected val npcs = ArrayList<Npc>()
    private val locs = ArrayList<LocInfo>()

    fun at(x: Int, y: Int, level: Int = id.level): CoordGrid = CoordGrid(copyBase.x + x - origin.x, copyBase.z + y - origin.z, level)

    fun at(c: CoordGrid): CoordGrid = at(c.x, c.z, c.level)

    fun real(c: CoordGrid): CoordGrid = CoordGrid(c.x - copyBase.x + origin.x, c.z - copyBase.z + origin.z, c.level)

    fun contains(c: CoordGrid): Boolean {
        val x = c.x - copyBase.x + origin.x
        val z = c.z - copyBase.z + origin.z
        return x in id.minX..id.maxX && z in id.minY..id.maxY
    }

    /** The player in this room's copy and alive: the owner, or with the owner down, the next of the party still up. */
    fun player(): Player? =
        owner.takeIf { contains(it.coords) && standing(it) && it.isSlotAssigned && it !in fallen }
            ?: helpers.firstOrNull { contains(it.coords) && standing(it) && it.isSlotAssigned && it !in fallen && d.raids.bots?.isBot(it) != true }

    /** With deaths off a killing hit leaves you on 0 hitpoints until the death hook puts you back on 1: still standing. */
    private fun standing(p: Player): Boolean = p.hitpoints > 0 || org.rsmod.api.player.PracticeSettings.noDeaths(p)

    /** The player, if in this room's copy, at any HP (at 0 with no-deaths they're still here: the HUD, the maze). */
    fun present(): Player? = owner.takeIf { contains(it.coords) && it.isSlotAssigned }

    /** The player, if inside the arena (past the entry barrier). */
    fun inside(): Player? = player()?.takeIf { inArena(real(it.coords)) }

    /** Others raiding with the owner (bots, for now), in the room the same way the owner is. */
    val helpers = ArrayList<Player>()

    /** Everyone in the arena, the owner first. */
    fun party(): List<Player> =
        (listOf(owner) + helpers).filter { it.isSlotAssigned && it !in fallen && standing(it) && contains(it.coords) && inArena(real(it.coords)) }

    /** Party members who died while others fought on: in the room's spectating area until it's done, wipes or resets. */
    val fallen = LinkedHashSet<Player>()

    /** The room's spectating cages (real tiles), where the dead wait out the room: the cache's cage markers. */
    open val deadSpots: List<CoordGrid>
        get() = listOf(entry)

    /** Whether anyone in the party besides [p] (bots aside) is still up in here: if not, [p] dying wipes the room. */
    fun othersStanding(p: Player): Boolean =
        (listOf(owner) + helpers).any { it !== p && it.isSlotAssigned && it !in fallen && d.raids.bots?.isBot(it) != true && contains(it.coords) && it.hitpoints > 0 }

    /** [p] died with others still up: they watch the rest of the room from its spectating area, out of reach. */
    fun fall(p: Player) {
        fallen += p
        if (p !in watchers) watchers += p
        val taken = fallen.filter { it !== p }.map { real(it.coords) }
        jump(p, at(deadSpots.firstOrNull { it !in taken } ?: deadSpots.random()))
    }

    /** The dead come out of the spectating area (the room done, or starting over). */
    fun raiseFallen() {
        for (p in fallen) {
            watchers -= p
            if (p.isSlotAssigned && contains(p.coords)) jump(p, at(entry))
        }
        fallen.clear()
    }

    abstract fun inArena(c: CoordGrid): Boolean

    /** Where the player stands to start: in front of the entry barrier (real tile). */
    abstract val entry: CoordGrid

    /** The supply chest's tile and facing, outside the barrier (real tile). */
    abstract val chest: Pair<CoordGrid, LocAngle>

    /** Puts the room's NPCs and locs down (the room is idle until [start]). */
    abstract fun build()

    /** The player came through the entry barrier: the room's timer starts. */
    open fun start() {
        if (t >= 0) return
        t = 0
        for (n in unseen) if (n.isSlotAssigned) d.npcRepo.reveal(n)
        unseen.clear()
        org.rsmod.api.player.SurgeCooldown.resume(owner)
        onStart()
    }

    protected open fun onStart() {}

    private val unseen = ArrayList<Npc>()

    /**
     * [npc] stays off the clients until the party comes through the barrier: the game only puts these down as the fight
     * starts, and client plugins (ToB QoL, Blert) start their room timers on seeing them.
     */
    protected fun unseenUntilStart(npc: Npc): Npc {
        d.npcRepo.hide(npc, Int.MAX_VALUE)
        unseen += npc
        return npc
    }

    fun tick() {
        overkill.clear()
        showLateHeals()
        if (t < 0) {
            idle()
            hud()
            return
        }
        step()
        if (cleared && !announced) announce()
        t++
        hud()
    }

    private var announced = false

    /** The tick the player first stood outside the arena after the room was cleared (-1 while inside). */
    var outSince = -1

    /** Whether this room's copy has a Formidable passage out (players walk to it once the room is clear). */
    fun hasPassage(): Boolean = passages.isNotEmpty()

    /** A tile in front of one of the room's passages and the passage's own tile (real tiles), for walking it. */
    fun passageApproach(): Pair<CoordGrid, CoordGrid>? {
        for ((at, _) in passages) {
            for ((dx, dz) in STEPS) {
                if (id.onLine(CoordGrid(at.x + dx, at.z + dz, at.level))) return CoordGrid(at.x - dx, at.z - dz, at.level) to at
            }
        }
        return null
    }

    private val passages by lazy { findLocs(SoloRaidScript.PASSAGE).also { ps -> logger.info { "tob ${id}: passages ${ps.map { it.first }}" } } }

    /** The game's wave message: this room's time and the raid's running total. */
    private fun announce() {
        announced = true
        for (p in fallen.toList()) if (p.isSlotAssigned) p.mes("Your party cleared ${id.label}: you're back with them.")
        raiseFallen()
        val total = (if (id == TobRoom.MAIDEN) 0 else d.raids.raidTicks[owner.username] ?: 0) + t
        d.raids.raidTicks[owner.username] = total
        val mode = if (entryMode) "Entry" else "Normal"
        // the game's wording: RuneLite and Blert strip the tags and read "complete!Duration: m:ss.cc"
        mes("Wave '${id.label}' ($mode Mode) complete!<br>Duration: <col=ff0000>${raidTime(t)}</col><br>Total: <col=ff0000>${raidTime(total)}</col>")
        owner.mes("The vampyres are impressed by your prowess. <col=ff0000>Check the chest</col> to see what they've sent you.")
        refresh(owner)
    }

    /**
     * A room done: every stat below its base (hitpoints and prayer too) goes back up to it, boosts are left alone, special
     * attack goes to 100% with its regen starting over, run energy to full, and a surge potion's cooldown waits for
     * the next room.
     */
    private fun refresh(p: Player) {
        topUp(p)
        org.rsmod.api.player.SurgeCooldown.pause(p)
    }

    private fun topUp(p: Player) {
        for (type in ServerCacheManager.getStats().values) {
            val stat = dev.openrune.rscm.RSCM.getReverseMapping(RSCMType.STAT, type.id)
            if (p.stat(stat) < p.statBase(stat)) p.statRestore(stat)
        }
        p.specialEnergy = org.rsmod.api.config.constants.sa_max_energy
        p.softTimer("timer.spec_regen", org.rsmod.api.config.constants.spec_regen_interval)
        p.runEnergy = org.rsmod.api.config.constants.run_max_energy
    }

    /** The rotten tomato's last practice start in this room, for its Reset. */
    var practice: ((ProtectedAccess) -> Unit)? = null

    /**
     * The rotten tomato's practice starts: the room starts over with the owner on the first of [tiles] and the rest of the
     * party on the others in turn, everyone topped up as after a room. After a 3-2-1 over the owner's head the room's
     * clock starts and [then] jumps its state on to where the practice begins.
     */
    protected fun practiceStart(access: ProtectedAccess, tiles: List<CoordGrid>, then: () -> Unit) {
        val others = helpers.filter { it.isSlotAssigned && contains(it.coords) }
        restartAt(access, tiles.first(), alsoUnderFade = {
            for ((i, p) in others.withIndex()) {
                p.clearInteractionRoute()
                p.frozen = false
                jump(p, at(tiles[(i + 1) % tiles.size]))
            }
            for (p in listOf(owner) + others) topUp(p)
        }, after = {
            owner.say("3")
            later(COUNTDOWN_STEP) { owner.say("2") }
            later(COUNTDOWN_STEP * 2) { owner.say("1") }
            later(COUNTDOWN_STEP * 3) {
                owner.say("Go!")
                start()
                then()
            }
        })
    }

    /* ---- the recording: every tick of the room in Blert's shape (stage events), to set beside real raids */

    private val recording = StringBuilder()

    /** Where the room is in Blert's stage numbering (10 Maiden ... 15 Verzik). */
    private val stage: Int
        get() = 10 + id.ordinal

    /** Everyone's tile and hitpoints at the start of this tick (where the last tick left them). */
    /**
     * The tick's end, after the players' and NPCs' turns (hits queued this tick have landed, everyone has moved): the
     * recording's snapshot of the tick just played, then the room's own [late].
     */
    fun lateTick() {
        if (t >= 1) snapshot(t - 1)
        late()
    }

    private fun snapshot(tick: Int) {
        if (recording.length > MAX_RECORDING) return
        for (p in listOf(owner) + helpers) {
            if (!p.isSlotAssigned || p.hitpoints <= 0 || !contains(p.coords)) continue
            val r = real(p.coords)
            recording.append("{\"type\":4,\"stage\":$stage,\"tick\":$tick,\"xCoord\":${r.x},\"yCoord\":${r.z},\"plane\":${r.level},")
                .append("\"player\":{\"name\":\"${p.username}\",\"hitpoints\":${(p.hitpoints shl 16) or p.baseHitpointsLvl}}}\n")
        }
        for (n in npcs) {
            if (!n.isSlotAssigned) continue
            val r = real(n.coords)
            recording.append("{\"type\":8,\"stage\":$stage,\"tick\":$tick,\"xCoord\":${r.x},\"yCoord\":${r.z},\"plane\":${r.level},")
                .append("\"npc\":{\"id\":${n.visType.id},\"roomId\":${n.slotId},\"hitpoints\":${(n.hitpoints.coerceAtLeast(0) shl 16) or n.baseHitpointsLvl}}}\n")
        }
    }

    /** Notes an attack (Blert's NPC_ATTACKED, type 10; [attack] is Blert's NpcAttack number) at this tick. */
    fun recordAttack(npc: Npc, attack: Int) {
        if (recording.length > MAX_RECORDING) return
        val r = real(npc.coords)
        val target = player()?.username ?: ""
        recording.append("{\"type\":10,\"stage\":$stage,\"tick\":$t,\"xCoord\":${r.x},\"yCoord\":${r.z},")
            .append("\"npc\":{\"id\":${npc.id},\"roomId\":${npc.slotId}},\"npcAttack\":{\"attack\":$attack,\"target\":\"$target\"}}\n")
    }

    /** Notes a player's hit landing on one of the room's NPCs (our own event, 1000: who, with what, for how much). */
    fun recordHit(npc: Npc, hit: Hit) {
        if (recording.length > MAX_RECORDING || !hit.isFromPlayer) return
        val p = hit.resolvePlayerSource(d.players) ?: return
        recording.append("{\"type\":1000,\"stage\":$stage,\"tick\":$t,\"xCoord\":0,\"yCoord\":0,")
            .append("\"hit\":{\"player\":\"${p.username}\",\"roomId\":${npc.slotId},\"weapon\":${hit.righthandType()?.id ?: -1},\"damage\":${hit.damage}}}\n")
    }

    /** Notes a room event of Blert's [type] with its fields ([json]: the inside of an object) at [tick], on [at] (a real tile). */
    fun recordEvent(type: Int, json: String, at: CoordGrid? = null, tick: Int = t) {
        if (recording.length > MAX_RECORDING) return
        recording.append("{\"type\":$type,\"stage\":$stage,\"tick\":$tick,\"xCoord\":${at?.x ?: 0},\"yCoord\":${at?.z ?: 0},$json}\n")
    }

    /** The attempt's recording so far (what [saveRecording] writes out). */
    fun recordingText(): String = recording.toString()

    /** Writes the recording to .data/recordings (one file per attempt at the room). */
    private fun saveRecording() {
        if (recording.isEmpty()) return
        try {
            val dir = java.io.File(".data/recordings")
            dir.mkdirs()
            val stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
            java.io.File(dir, "${id.name.lowercase()}-${if (entryMode) "entry" else "normal"}-$stamp-${owner.username.lowercase()}.jsonl").writeText(recording.toString())
        } catch (_: Exception) {
        }
        recording.setLength(0)
    }

    /**
     * The map clock on the tick the player stood on the last room's exit line (just through its Formidable passage):
     * the room's 4-tick instance cycle counts from there. Coming in any other way, it counts from arrival.
     */
    var anchor: Int = builtAt

    /**
     * Where the instance is in its 4-tick cycle, numbered as the client's instance timer shows it (3 on the tick you
     * stand on the line, 0 the tick after). Nylocas waves, Sotetseg waking and Xarpus's exhumeds all come on 1
     * (a real clip).
     */
    val instanceTick: Int
        get() = Math.floorMod(d.mapClock.cycle - anchor - 1, INSTANCE_CYCLE)

    /** The room's boss, whose hitpoints the HUD's bar shows while the fight is on (null: no bar). */
    protected open fun barBoss(): Npc? = null

    /** What the HUD's bar shows this tick (null: no bar - the room hasn't started, or it's clear). */
    protected open fun progress(): TobHud.Bar? {
        if (t < 0 || cleared) return null
        val boss = barBoss()?.takeIf { it.isSlotAssigned } ?: return null
        return TobHud.bar(TobHud.FIGHT, boss.hitpoints, boss.baseHitpointsLvl)
    }

    protected fun hud() {
        val members = listOf(owner) + helpers
        for (w in watchers) if (w.isSlotAssigned) {
            TobHud.update(w, progress(), members)
            hudFor(w)
            timer(w)
        }
        if (owner.isSlotAssigned && contains(owner.coords)) timer(owner)
        for (h in helpers) if (h.isSlotAssigned && contains(h.coords) && TobHud.isOpen(h)) timer(h)
        // the HUD stays up for the player at 0 HP (no-deaths) as the timer does
        val p = owner.takeIf { contains(it.coords) && it.isSlotAssigned } ?: return
        TobHud.update(p, progress(), members)
        hudFor(p)
    }

    /** The instance timer box, in the timed rooms until the boss is dead: every tick, for everyone in the room, dead or alive. */
    private fun timer(viewer: Player) {
        if (id !in TIMED_ROOMS || cleared) return InstanceTimer.close(viewer, d.eventBus)
        InstanceTimer.show(viewer, if (instanceTick == 0) INSTANCE_CYCLE else instanceTick, d.eventBus)
        if (System.getenv("TOB_TIMER_TRACE") != null) println("tobtimer ${owner.username} ${viewer.username} clock ${d.mapClock.cycle} t $t shows ${if (instanceTick == 0) INSTANCE_CYCLE else instanceTick} open ${viewer.ui.containsOverlay("interface.tob_instance_timer")}")
    }

    /** Each tick, for each player seeing this room's HUD: anything the room shows on top of it. */
    protected open fun hudFor(viewer: Player) {
        NyloCount.close(viewer, d.eventBus)
    }

    /** A tick before the room has started. */
    protected open fun idle() {}

    /** A tick of the room ([t] is this tick). */
    protected abstract fun step()

    /** After the tick's npc and player processing (hits have landed). */
    open fun late() {}

    private val overkill = Overkill<Npc>()

    /**
     * A hit of [dealt] is landing on [npc]. A boss whose bar it empties is overkilled when a hit queued on it after the
     * killing one is still to come: one landing on the emptied bar later this tick (it shows 0), or dragon claws' second
     * pair. The death the kill queued then runs that tick and not the next. A hit queued BEFORE the killing one and
     * still in flight (a thrall's, a projectile fired earlier) doesn't count: it has to land (the owner; tob-recorder,
     * death animation against the killing splat: a 0 after the kill, with it - Maiden 132 of 133, Bloat 45 of 45,
     * Sotetseg 15 of 15, Verzik 40 of 40; claws' first pair kills 6 of 6 with it, their second pair 3 of 3 a tick on;
     * a thrall's hit landing the tick after the kill, a tick on 4 of 4).
     */
    fun noteHit(npc: Npc, dealt: Int) {
        val floor = floor(npc) ?: return
        overkill.note(npc, npc.hitpoints, dealt, floor) { npc.queueList.queuedAfterCurrent(HIT_QUEUE) }
    }

    /** [npc]'s bar was emptied this tick by a hit that wasn't the last queued on it ([noteHit]). */
    protected fun overkilled(npc: Npc): Boolean = overkill.has(npc)

    /** A hit landing on one of this room's NPCs: the damage it does (null: not ours, leave it). */
    open fun land(npc: Npc, hit: Hit): Int? = null

    /** [by]'s spell splashed on one of this room's NPCs this tick; [attackSpeed] is their attack delay for it. */
    open fun splashed(npc: Npc, by: Player, attackSpeed: Int) {}

    /** Whether one of this room's NPCs can be attacked right now. */
    open fun attackable(npc: Npc): Boolean = true

    /** Whether clicking one of this room's NPCs while it can't be attacked leaves you standing (facing it) instead of walking up. */
    open fun holdsApproach(npc: Npc): Boolean = false

    /** Whether [by] can attack one of this room's NPCs right now. */
    open fun attackable(npc: Npc, by: Player): Boolean = attackable(npc)

    /**
     * A hit on one of this room's NPCs is being queued: a room can note how things stand now in [hit]'s queue tag, for
     * [land]/[healedByHits] to go by when it lands (what counts is the moment it was thrown, not when it lands).
     */
    open fun queued(npc: Npc, hit: org.rsmod.game.hit.HitBuilder) {}

    /** The player [hit] came from, if any, while they're still in the room's party. */
    fun attacker(hit: Hit): Player? = if (hit.isFromPlayer) hit.resolvePlayerSource(d.players)?.takeIf { it in party() } else null

    fun attacker(hit: org.rsmod.game.hit.HitBuilder): Player? {
        if (!hit.isFromPlayer) return null
        val uid = hit.sourceUid ?: return null
        return org.rsmod.game.entity.player.PlayerUid(uid).resolve(d.players)?.takeIf { it in party() }
    }

    /** Whether hits on one of this room's NPCs heal it right now instead of hurting it. */
    open fun healedByHits(npc: Npc, hit: Hit): Boolean = false

    /** Whether [p]'s prayer doesn't drain in this room now. */
    open fun holdsPrayer(p: Player): Boolean = false

    /** Whether [player]'s attack of [type] on [npc] gives no experience: it can't hurt the npc as it stands now. */
    open fun blocksXp(npc: Npc, player: Player, type: HitType): Boolean = false

    /** Whether hits on [npc] land with no hitsplat or health bar (a Nylo death indicator's hidden one). */
    open fun hidesSplats(npc: Npc): Boolean = false

    /** The lowest an NPC's hitpoints can be taken by a hit (null: not ours). */
    open fun floor(npc: Npc): Int? = null

    open fun owns(npc: Npc): Boolean = npc in npcs

    /** A click on one of the room's locs (by real tile): true when handled. */
    open suspend fun opLoc(name: String, at: CoordGrid, op: Int, access: ProtectedAccess): Boolean = false

    /** Autopilot (tests): what to attack, where to stand to start, and a state line for the log. */
    open fun autoTarget(): Npc? = null

    open val autoStart: CoordGrid
        get() = entry

    /** Autopilot: anything the room needs doing that isn't an attack (e.g. the maze portal). */
    open fun autoAct(p: Player) {}

    open fun debug(): String = ""

    /** The player walked out of the last room after clearing it. */
    open fun leftAfterClear() {}

    /** Whether stepping out of the arena once it's clear takes you on (false: the room has its own way out). */
    open val walkOn: Boolean = true

    /** The potato's Restart room (and the tomato's freeze practice): [alsoUnderFade] runs with the restart. */
    open fun restart(access: ProtectedAccess, alsoUnderFade: () -> Unit = {}) = restartAt(access, entry, alsoUnderFade)

    /**
     * The room starts over with [access]'s player on [tile], under [blink]'s fade: [alsoUnderFade] runs with the
     * restart, [after] once everyone can see again.
     */
    protected fun restartAt(access: ProtectedAccess, tile: CoordGrid, alsoUnderFade: () -> Unit = {}, after: () -> Unit = {}) {
        val p = access.player
        stop(p)
        // the game's line for a room starting over: ToB QoL drops its room timer on it (the trip out alone left a
        // running timer frozen, so only a second restart cleared it)
        for (q in (listOf(owner) + helpers + watchers).distinct()) if (q.isSlotAssigned && (contains(q.coords) || q in watchers)) q.mes(WIPE_LINE)
        blink({
            stop(p)
            jump(p, at(tile))
            resets++
            reset()
            alsoUnderFade()
        }, after)
    }

    /** A party member back outside the barrier as the leader restarts the room. */
    open fun bringBack(access: ProtectedAccess) = moveBack(access, entry)

    protected fun moveBack(access: ProtectedAccess, tile: CoordGrid) {
        stop(access.player)
        access.telejump(at(tile), org.rsmod.api.player.hook.TeleportType.Exempt)
    }

    private fun stop(p: Player) {
        p.clearInteractionRoute()
        p.resetFaceEntity()
        p.combatClearQueue()
        p.frozen = false
    }

    /**
     * A room starting over, done out of sight: the screen fades to black for the people with the room, [restart] runs,
     * they're taken to the lobby and straight back, and the screen fades in. The trip out is for RuneLite's Hub
     * ToB QoL, which only drops a room's times when its player changes region; the server's own `tob_room_attempt`
     * covers our plugins. Bots aren't taken (no client); nobody dies meanwhile.
     */
    fun blink(restart: () -> Unit, after: () -> Unit = {}) {
        val people = (listOf(owner) + helpers + watchers).distinct()
            .filter { it.isSlotAssigned && d.raids.bots?.isBot(it) != true && (contains(it.coords) || it in watchers) }
        val lobby = d.raids.lobby?.invoke()
        if (people.isEmpty() || lobby == null) {
            restart()
            after()
            return
        }
        val spared = people.filter { d.raids.undying.add(it) }
        for (p in people) fade(p, toBlack = true)
        d.queues.add(BLINK_FADE_TICKS) {
            // out first, the room starts over a tick later: started over with them still in it, the boss coming back
            // started ToB QoL's room timer, and the trip out a tick on froze it (an in-progress restart needed two)
            val before = people.filter { it.isSlotAssigned }.associateWith { it.coords }
            for (p in before.keys) jump(p, lobby)
            d.queues.add(1) {
            val live = d.raids.isLive(this)
            if (live) restart()
            val back = people.filter { it.isSlotAssigned && live }.associateWith { p -> if (p.coords != lobby) p.coords else before[p] ?: p.coords }
            for (p in back.keys) if (p.coords != lobby) jump(p, lobby)
            d.queues.add((BLINK_AWAY_TICKS - 1).coerceAtLeast(1)) {
                // a room closed meanwhile (back to the lobby) is left alone: only the screen comes back
                val stillLive = d.raids.isLive(this)
                for (p in people) if (p.isSlotAssigned) {
                    back[p]?.let { if (stillLive) jump(p, it) }
                    fade(p, toBlack = false)
                }
                d.queues.add(BLINK_FADE_TICKS) {
                    d.raids.undying -= spared.toSet()
                    for (p in people) if (p.isSlotAssigned) {
                        org.rsmod.api.player.cinematic.Cinematic.closeFadeOverlay(p, d.eventBus)
                        // the fade stood in the HUD's slot: open again, it shows no fight until the room starts
                        if (stillLive && TobHud.inRaid(p)) TobHud.open(p, d.eventBus)
                    }
                    if (stillLive) after()
                }
            }
            }
        }
    }

    private fun fade(p: Player, toBlack: Boolean) {
        val (from, to) = if (toBlack) 255 to 0 else 0 to 255
        org.rsmod.api.player.cinematic.Cinematic.fadeOverlay(p, 0, from, 0, to, BLINK_FADE_CLIENT_CYCLES, d.eventBus)
    }

    private var attempt = 0

    /**
     * The room starting over (Restart room, or put back after a death): `tob_room_attempt` changes for everyone with
     * the room, so the client plugins drop what they gathered on the last attempt (SERVER_DATA.md §4).
     */
    private fun newAttempt() {
        val members = listOf(owner) + helpers
        // the varp has to change for every viewer, or a plugin keeps its last attempt (a new room starts its count again,
        // so its first restart could set the value a viewer already had, and only the second one reset the timer)
        val held = (members + watchers).filter { it.isSlotAssigned }.map { it.vars["varp.tob_room_attempt"] }.toSet()
        do attempt = attempt % ROOM_ATTEMPT_MAX + 1 while (attempt in held && held.size < ROOM_ATTEMPT_MAX)
        for (p in (members + watchers).distinct()) {
            if (!p.isSlotAssigned) continue
            org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(p, "varp.tob_room_attempt", attempt)
            // no fight is on until the new attempt starts: hud() skips anyone a death put outside the room
            if (TobHud.isOpen(p)) TobHud.update(p, null, members) else TobHud.clearBar(p)
        }
    }

    /** The player died in here: the room goes back to how it was. */
    /** The map clock on which the party's leader goes through the barrier (the rest go in with them on that tick, not before). */
    var passAt: Int = -1

    open fun reset() {
        newAttempt()
        passAt = -1
        raiseFallen()
        cleanup()
        unseen.clear()
        cleared = false
        announced = false
        t = -1
        build()
    }

    fun cleanup() {
        saveRecording()
        for (n in npcs) if (n.isSlotAssigned) delete(n)
        npcs.clear()
        for (l in locs) d.locRepo.del(l, Int.MAX_VALUE)
        locs.clear()
        onCleanup()
    }

    protected open fun onCleanup() {}

    /* ---- helpers */

    fun spawn(type: String, real: CoordGrid, hp: Int? = null, walk: Boolean = true, facing: org.rsmod.game.map.Direction? = null): Npc {
        val npc = Npc(type, at(real))
        if (facing != null) npc.respawnDir = facing
        d.npcRepo.add(npc, Int.MAX_VALUE)
        npc.respawns = false
        npc.survivesErrors = true
        npc.ignoreCombatInteractions = true
        npc.moveRestrict = MoveRestrict.PassThru
        npc.defaultMoveSpeed = MoveSpeed.Walk
        if (hp != null) {
            npc.baseHitpointsLvl = hp
            npc.hitpoints = hp
        }
        d.instances.attachNpc(session.id, npc)
        npcs += npc
        applyTobXpBonus(npc)
        return npc
    }

    fun despawn(npc: Npc) {
        npcs.remove(npc)
        if (npc.isSlotAssigned) delete(npc)
    }

    /** Off the map, its look put back first: the protocol hands its avatar to the next npc spawned. */
    private fun delete(npc: Npc) {
        restoreLook(npc)
        if (unseen.remove(npc)) d.npcRepo.reveal(npc)
        d.npcRepo.del(npc, Int.MAX_VALUE)
    }

    /**
     * The Theatre bosses' xp bonus as the main game gives it, by the size of this party ([TobXpBonusRow]); the cache's
     * stats alone give Bloat +37% where the game gives +70% (the owner: XP drop's predicted hit read 46 for a 57).
     */
    fun applyTobXpBonus(npc: Npc) {
        val id = npc.visType.id
        val row = TobXpBonusRow.all().firstOrNull { it.npc.id == id } ?: return
        val size = party().size
        npc.combatXpMultiplier = when {
            size >= 5 -> row.five
            size == 4 -> row.four
            else -> row.upToThree
        }
    }

    /** Undo anything this room did to [npc]'s look that the next npc on its avatar mustn't start with. */
    protected open fun restoreLook(npc: Npc) {}

    fun transmog(npc: Npc, type: String) {
        ServerCacheManager.getNpc(type.asRSCM(RSCMType.NPC))?.let {
            npc.transmog(it, Int.MAX_VALUE)
            // its xp the new form's, as client plugins (XP drop's predicted hit) read it off the form you're hitting
            npc.assignCombatXpMultiplier()
            applyTobXpBonus(npc)
        }
    }

    fun loc(type: String, real: CoordGrid, angle: LocAngle = LocAngle.West, shape: LocShape = LocShape.GroundDecor): LocInfo {
        val l = d.locRepo.add(at(real), type, Int.MAX_VALUE, angle, shape)
        locs += l
        return l
    }

    fun delLoc(l: LocInfo) {
        if (locs.remove(l)) d.locRepo.del(l, Int.MAX_VALUE)
    }

    /** A sound heard by everyone within [radius] of a tile (real coords). */
    fun sound(synth: String, real: CoordGrid, radius: Int, delay: Int = 0) {
        d.worldRepo.soundArea(at(real), synth, delay = delay, radius = radius)
    }

    /** A graphic on a tile (real coords). */
    fun gfx(spot: String, real: CoordGrid, height: Int = 0, delay: Int = 0) {
        d.worldRepo.spotanimMap(SpotanimType(spot.asRSCM(RSCMType.SPOTANIM)), at(real), height, delay)
    }

    /** A projectile from [from] to a player ([homing]) or a tile; returns the ticks until it lands. */
    fun proj(spot: String, from: Npc, to: Player?, toTile: CoordGrid? = null, delay: Int = 30, speed: Int = 10, startHeight: Int = 85, endHeight: Int = 31, angle: Int = 16, offset: Int = 0, progress: Int = from.size * 64, fromTile: Boolean = false, fromSw: Boolean = false): Int {
        val target = to?.coords ?: at(toTile!!)
        val src = if (fromSw) from.coords else from.coords.translate(from.size / 2, from.size / 2)
        val dist = max(abs(src.x - target.x), abs(src.z - target.z))
        val end = delay + offset + speed * dist
        val p =
            ProjAnim(
                spotanim = spot.asRSCM(RSCMType.SPOTANIM),
                startHeight = startHeight,
                endHeight = endHeight,
                startTime = delay,
                endTime = end,
                angle = angle,
                progress = progress,
                sourceIndex = if (fromTile) 0 else from.slotId + 1,
                targetIndex = to?.let { -(it.slotId + 1) } ?: 0,
                startCoord = src,
                endCoord = target,
            )
        d.worldRepo.projAnim(p)
        return (end + 29) / 30
    }

    /** A projectile between two tiles (real coords), e.g. a split off a player; returns ticks to land. */
    fun projTiles(spot: String, fromReal: CoordGrid, toReal: CoordGrid, delay: Int = 0, speed: Int = 10, startHeight: Int = 40, endHeight: Int = 0, angle: Int = 16, target: Player? = null, start: Int? = null, progress: Int = 0): Int {
        val src = at(fromReal)
        val dst = target?.coords ?: at(toReal)
        val dist = max(abs(src.x - dst.x), abs(src.z - dst.z))
        val end = delay + speed * max(1, dist)
        // [start]: when it leaves, if not at [delay] (the landing still counts from [delay])
        val p = ProjAnim(spot.asRSCM(RSCMType.SPOTANIM), startHeight, endHeight, start ?: delay, end, angle, progress, 0, target?.let { -(it.slotId + 1) } ?: 0, src, dst)
        d.worldRepo.projAnim(p)
        return (end + 29) / 30
    }

    /**
     * A hit on the player now (a tick's delay, as hits land): [prayer] is the protection prayer that applies and what it
     * keeps off (1.0 blocks it all, 0.5 halves it). The damage is worked out here, so the hit goes in typeless.
     */
    /** Queues a hit on [p] ([delay] ticks); returns the damage it will deal (after Entry mode and prayer). */
    fun hurt(
        p: Player,
        damage: Int,
        prayer: String? = null,
        blocks: Double = 1.0,
        source: Npc? = null,
        delay: Int = 1,
        hitmark: dev.openrune.types.HitmarkTypeGroup = org.rsmod.api.config.refs.done.hitmark_groups.regular_damage,
        overhit: Boolean = false,
        veng: Boolean = true,
        recoil: Boolean = true,
        entryHalves: Boolean = true,
    ): Int {
        var dmg = if (entryMode && entryHalves) damage / 2 else damage
        if (prayer != null && p.vars[protectVarbit(prayer)] == 1) dmg = (dmg * (1.0 - blocks)).toInt()
        dmg = dmg.coerceAtLeast(0)
        val delay = delay.coerceAtLeast(1)
        // capped to your hitpoints as it's queued (what lets you tick eat), unless it can [overhit]; only a hit with its
        // npc behind it sets off vengeance, so a [veng]-proof one goes in without one
        val queued = if (overhit) dmg else minOf(dmg, p.hitpoints.coerceAtLeast(0))
        if (veng && !recoil) {
            // Verzik's first two phases: vengeance goes off on the hit but sends nothing back
            p.queueHit(delay, HitType.Typeless, queued, d.playerHits, hitmark)
            if (queued > 0) later(delay) { dudVengeance(p) }
        } else if (veng && source != null && source.isSlotAssigned) {
            p.queueHit(source, delay, HitType.Typeless, queued, d.playerHits, hitmark, capToHitpoints = false)
        } else {
            p.queueHit(delay, HitType.Typeless, queued, d.playerHits, hitmark)
        }
        return dmg
    }

    private fun dudVengeance(p: Player) {
        if (!p.isSlotAssigned || p.hitpoints <= 0 || p.vars["varbit.vengeance_rebound"] != 1) return
        org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(p, "varbit.vengeance_rebound", 0)
        p.say("Taste vengeance!")
    }

    /**
     * Telejumps [p] to [dest] (an instance coord) and moves the build area with it on the same tick, so the
     * scene rebuild goes out with the teleport. Without that, a jump made after this cycle's build-area pass
     * (Sote's realm is ~77 tiles off the arena) can leave the client drawing the model in the old scene.
     */
    fun jump(p: Player, dest: CoordGrid) {
        org.rsmod.game.entity.util.PathingEntityCommon.telejump(p, d.collision, dest)
        // an animation that stalls walking (Sote's teleport impact) would keep the model on the arrival tile while
        // the player walks off: drop it with the jump
        p.resetAnim()
        val zone = org.rsmod.map.zone.ZoneKey.from(dest)
        p.buildArea = zone.translate(-BUILD_RADIUS, -BUILD_RADIUS).toCoords()
        p.clientCycle.forceSceneRebuild()
    }

    /** Every loc of [type] in this room's copy, as (real tile, loc). */
    fun findLocs(type: String): List<Pair<CoordGrid, LocInfo>> {
        val id = type.asRSCM(RSCMType.LOC)
        val out = ArrayList<Pair<CoordGrid, LocInfo>>()
        val levels = if (this.id.allLevels) 0..3 else 0..3
        for (level in levels) {
            var zx = this.id.minX
            while (zx <= this.id.maxX) {
                var zz = this.id.minY
                while (zz <= this.id.maxY) {
                    for (l in d.locRepo.findAll(org.rsmod.map.zone.ZoneKey.from(at(zx, zz, level)))) if (l.id == id) out += real(l.coords) to l
                    zz += 8
                }
                zx += 8
            }
        }
        return out
    }

    /** Marks [size]x[size] tiles from [realSw] as solid to players (a boss you can't walk under), or clears them. */
    fun blockPlayers(realSw: CoordGrid, size: Int, block: Boolean, flag: Int = org.rsmod.routefinder.flag.CollisionFlag.BLOCK_PLAYERS) {
        val sw = at(realSw)
        for (x in 0 until size) for (z in 0 until size) {
            if (block) d.collision.add(sw.x + x, sw.z + z, sw.level, flag)
            else d.collision.remove(sw.x + x, sw.z + z, sw.level, flag)
        }
    }

    /** A damage hitsplat on [npc] without touching its hitpoints ([hp] of [max]: what it stands at after). */
    fun showDamage(
        npc: Npc,
        damage: Int,
        hp: Int,
        max: Int,
        hitmark: dev.openrune.types.HitmarkTypeGroup = org.rsmod.api.config.refs.done.hitmark_groups.regular_damage,
    ) {
        if (!npc.isSlotAssigned) return
        val group = if (damage > 0) hitmark else org.rsmod.api.config.refs.done.hitmark_groups.zero_damage
        val id = group.lit.asRSCM(RSCMType.HITMARK)
        val mark = org.rsmod.game.hit.Hitmark.fromNoSource(self = id, source = id, public = id, damage = damage, delay = 0)
        npc.showHitmark(mark)
        // its health bar with it, as any NPC hit shows (the client lets it fade when the hits stop)
        val bar = runCatching { npc.visHeadbar(org.rsmod.api.config.refs.params.headbar) }.getOrNull() ?: return
        // never empty while it lives: an empty bar reads as dead to the client, which hides it and its options (the owner)
        val fill = if (hp <= 0) 0 else (bar.segments * hp / max.coerceAtLeast(1)).coerceIn(1, bar.segments)
        npc.showHeadbar(org.rsmod.game.headbar.Headbar.fromNoSource(bar.id, bar.id, fill, fill, 0, 0))
    }

    /** Heals [npc] by [amount] (capped at its max), with the heal hitsplat, and updates the HUD's bar. */
    fun healNpc(npc: Npc, amount: Int) {
        if (amount <= 0 || !npc.isSlotAssigned) return
        npc.heal(amount, showHitsplat = true)
        hud()
    }

    private val lateHeals = ArrayList<Pair<Npc, Int>>()

    /**
     * A heal from [late] (after the tick's hits): the hitpoints go back on now, and its heal splat goes out as the next
     * tick starts - one set this late in the cycle never reached the clients (the reds' heals on Verzik, the owner).
     */
    fun healNpcLate(npc: Npc, amount: Int) {
        if (amount <= 0 || !npc.isSlotAssigned) return
        val healed = npc.heal(amount)
        if (healed > 0) lateHeals += npc to healed
        hud()
    }

    private fun showLateHeals() {
        for ((npc, healed) in lateHeals) {
            if (!npc.isSlotAssigned) continue
            val hp = npc.hitpoints
            npc.hitpoints = (hp - healed).coerceAtLeast(0)
            npc.heal(healed, showHitsplat = true)
            npc.hitpoints = hp
        }
        lateHeals.clear()
    }

    /**
     * One step of the game's plain NPC movement toward a tile: diagonally if it can, else along x, else along z
     * (real coords). Returns false when every way is blocked.
     */
    fun stepToward(npc: Npc, tx: Int, tz: Int, avoid: (CoordGrid) -> Boolean = { false }): Boolean {
        val r = real(npc.coords)
        val sx = sign(tx - r.x)
        val sz = sign(tz - r.z)
        if (sx == 0 && sz == 0) return false
        val options = listOf(sx to sz, sx to 0, 0 to sz).filter { (x, z) -> x != 0 || z != 0 }.distinct()
        for ((x, z) in options) {
            if (canStep(npc, r, x, z) && !avoid(CoordGrid(r.x + x, r.z + z, r.level))) {
                npc.walk(at(r.x + x, r.z + z, r.level))
                return true
            }
        }
        return false
    }

    /** Whether an npc of its size can step from [r] by (dx, dz) - every tile of its new edge must be open. */
    private fun canStep(npc: Npc, r: CoordGrid, dx: Int, dz: Int): Boolean {
        val size = npc.size
        for (i in 0 until size) {
            for (j in 0 until size) {
                val c = CoordGrid(r.x + dx + i, r.z + dz + j, r.level)
                if (blocked(c)) return false
            }
        }
        return true
    }

    /** Entry mode (fixed when the room is built): bosses have far fewer hitpoints and hit about half as hard. */
    val entryMode: Boolean = d.raids.isEntry(owner)

    /**
     * Hitpoints for this mode: [normal] on Normal mode; on Entry mode [entryValue] if known, else
     * [ENTRY_HP_PERCENT]% of the five-player Normal hitpoints ([normal] is the solo value, 75% of that).
     */
    fun hp(normal: Int, entryValue: Int? = null): Int =
        if (!entryMode) normal else entryValue ?: maxOf(1, normal * 4 / 3 * ENTRY_HP_PERCENT / 100)

    /**
     * A boss's Entry mode hitpoints from its five-player base value. Blert's Entry raids: a solo's bosses have 20%
     * (Maiden 500, Bloat 320, Xarpus 680, Verzik 240 / 320 / 320), a four's 80% (Xarpus 2720, Verzik 960 / 1280 /
     * 1280). Two and three aren't recorded; they're taken as 40% and 60%. The four's Nylocas Vasilias (1440) and
     * Sotetseg (2240) put their five-player bases at 1800 and 2800.
     */
    fun entryHp(base: Int, partySize: Int = 1): Int = base * partySize.coerceIn(1, 5) / 5

    /** The whole team going in, not just whoever's through the barrier on the tick the room starts. */
    protected fun teamSize(): Int = (1 + helpers.count { it.isSlotAssigned }).coerceIn(1, 5)

    /** A boss's hitpoints from its five-player values: 87.5% of them for a four, 75% under (Jagex's notes); [entryHp] on Entry. */
    protected fun bossHp(five: Int, entryFive: Int, team: Int): Int =
        hp(five * (team + 3).coerceIn(6, 8) / 8, entryHp(entryFive, team))

    fun prays(p: Player, prayer: String): Boolean = p.vars[protectVarbit(prayer)] == 1

    private fun protectVarbit(prayer: String): String =
        when (prayer) {
            "melee" -> "varbit.prayer_protectfrommelee"
            "missiles" -> "varbit.prayer_protectfrommissiles"
            else -> "varbit.prayer_protectfrommagic"
        }

    /**
     * Whether [p]'s last click is a red one, on anything - still going, or set this tick or last (a Take with a full
     * inventory fails as it's made): a boss with them under it doesn't step out (the owner's recordings, 12/5).
     */
    fun redClicking(p: Player): Boolean = p.interaction != null || p.interactionSetAt >= d.mapClock.cycle - 1

    /** Runs [block] [ticks] ticks from now (on the world queue), if the room still stands. */
    fun later(ticks: Int, block: () -> Unit) {
        val epoch = resets
        d.queues.add(ticks.coerceAtLeast(1)) {
            try {
                if (epoch == resets && d.raids.isLive(this)) block()
            } catch (e: Exception) {
                com.github.michaelbull.logging.InlineLogger().error(e) { "tob solo: queued room action failed (${id})" }
            }
        }
    }

    /** Counts resets, so anything queued before one is dropped. */
    var resets = 0
        internal set

    fun mes(text: String) {
        owner.mes(text)
        for (w in watchers) if (w.isSlotAssigned) w.mes(text)
    }

    /** Players watching (a bot trio's spectators): they get the room's messages and its HUD. */
    val watchers = ArrayList<Player>()

    private val thrown = LinkedHashMap<Player, Int>()
    private val thrownAt = HashMap<Player, Npc>()
    private val energyAtStart = HashMap<Player, Int>()
    private var hitNext = 0
    private var hitSerial = 0
    private var specNext = 0
    private var specSerial = 0

    /** [damage] that [attacker] queued on [npc], one of the room's NPCs, this tick (their XP drop's hit). */
    fun thrownBy(attacker: Player, damage: Int, npc: Npc) {
        thrown.merge(attacker, damage.coerceAtLeast(0), Int::plus)
        thrownAt[attacker] = npc
    }

    /** Everyone's special energy as the cycle starts: a drop by the time their hits go out is a special attack. */
    fun noteSpecialEnergy() {
        energyAtStart.clear()
        for (p in listOf(owner) + helpers) if (p.isSlotAssigned) energyAtStart[p] = p.vars["varp.sa_energy"]
    }

    /**
     * Predicted hits: each attacker's damage thrown this tick, all their hits together, to everyone in the room
     * (watchers too), one `tob_party_hit_*` varp each: bits 0-10 the attacker's player index, 11-21 the damage, 22-29
     * a serial. Late in the cycle, so it goes out with the tick's XP drops.
     */
    fun sendThrownHits() {
        if (thrown.isEmpty()) return
        val viewers = (listOf(owner) + helpers + watchers).distinct().filter { it.isSlotAssigned && contains(it.coords) }
        for ((attacker, damage) in thrown) {
            hitSerial = hitSerial % PARTY_HIT_SERIAL_MAX + 1
            val value = (attacker.slotId and 0x7ff) or (damage.coerceAtMost(PARTY_HIT_DAMAGE_MAX) shl 11) or (hitSerial shl 22)
            val varp = PARTY_HIT_VARPS[hitNext]
            hitNext = (hitNext + 1) % PARTY_HIT_VARPS.size
            for (v in viewers) org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(v, varp, value)
            sendSpecial(attacker, damage, viewers)
        }
        thrown.clear()
        thrownAt.clear()
    }

    private var pingSerial = 0
    private var pingNext = 0
    private val pingedAt = java.util.WeakHashMap<Player, Int>()

    /**
     * A tile ping from a raider: the tile (bits 0-13 x, 14-27 z, 28-29 level) to `tob_party_ping_*`, then who pinged
     * (bits 0-10 their index, 11-18 a serial) to `tob_party_ping_from_*`, for everyone in the room. One a tick each,
     * only on a tile in this room.
     */
    fun ping(pinger: Player, tile: CoordGrid) {
        if (!contains(pinger.coords) || !contains(tile) || !pinger.isSlotAssigned) return
        val tick = d.mapClock.cycle
        if (pingedAt[pinger] == tick) return
        pingedAt[pinger] = tick
        val viewers = (listOf(owner) + helpers + watchers).distinct().filter { it.isSlotAssigned && contains(it.coords) }
        pingSerial = pingSerial % PARTY_PING_SERIAL_MAX + 1
        val where = (tile.x and 0x3fff) or ((tile.z and 0x3fff) shl 14) or ((tile.level and 0x3) shl 28)
        val from = (pinger.slotId and 0x7ff) or (pingSerial shl 11)
        val i = pingNext
        pingNext = (pingNext + 1) % PARTY_PING_VARPS.size
        for (v in viewers) {
            org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(v, PARTY_PING_VARPS[i], where)
            org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(v, PARTY_PING_FROM_VARPS[i], from)
        }
    }

    /**
     * Vengeance: who in the room has it up, as `tob_party_veng_*` (each a player index + 1, 0 for none, lowest first),
     * to everyone in the room; a varp is only written when it changes.
     */
    fun sendVengeance() {
        val viewers = (listOf(owner) + helpers + watchers).distinct().filter { it.isSlotAssigned && contains(it.coords) }
        if (viewers.isEmpty()) return
        val up = (listOf(owner) + helpers).distinct()
            .filter { it.isSlotAssigned && contains(it.coords) && it.vars["varbit.vengeance_rebound"] == 1 }
            .map { it.slotId + 1 }.sorted()
        for ((i, varp) in PARTY_VENG_VARPS.withIndex()) {
            val value = up.getOrElse(i) { 0 }
            for (v in viewers) if (v.vars[varp] != value) org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(v, varp, value)
        }
    }

    /**
     * Spec icons: a special attack from one of RuneLite's Special Attack Counter weapons, a miss (0) too, as a pair of
     * `tob_party_spec_*` varps: bits 0-10 the attacker's player index, 11-21 the damage, 22-25 the weapon (its index
     * in the counter), 26-29 a serial; and `tob_party_spec_target_*`: bits 0-15 the NPC's index, 16-19 the serial.
     */
    private fun sendSpecial(attacker: Player, damage: Int, viewers: List<Player>) {
        val before = energyAtStart[attacker] ?: return
        if (damage < 0 || attacker.vars["varp.sa_energy"] >= before) return
        val weapon = attacker.righthand?.id?.let { SPECIAL_COUNTER_WEAPONS[it] } ?: return
        val npc = thrownAt[attacker] ?: return
        specSerial = specSerial % PARTY_SPEC_SERIAL_MAX + 1
        val value = (attacker.slotId and 0x7ff) or (damage.coerceAtMost(PARTY_HIT_DAMAGE_MAX) shl 11) or (weapon shl 22) or (specSerial shl 26)
        val target = (npc.slotId and 0xffff) or (specSerial shl 16)
        val i = specNext
        specNext = (specNext + 1) % PARTY_SPEC_VARPS.size
        for (v in viewers) {
            org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(v, PARTY_SPEC_TARGET_VARPS[i], target)
            org.rsmod.api.player.vars.VarPlayerIntMapSetter.set(v, PARTY_SPEC_VARPS[i], value)
        }
    }

    /** Spectators (also [watchers]): unseen, untouchable, free to walk the room; never in [party]. */
    val spectators = LinkedHashSet<Player>()

    /** A room's own dice, set for dev replays so nothing else on the server (lobby bots and the like) shifts its rolls. */
    var ownRandom: java.util.Random? = null

    fun rand(n: Int): Int = ownRandom?.nextInt(n) ?: d.random.of(0, n - 1)

    fun rand(lo: Int, hi: Int): Int = ownRandom?.let { lo + it.nextInt(hi - lo + 1) } ?: d.random.of(lo, hi)

    fun chance(p: Double): Boolean = (ownRandom?.nextDouble() ?: d.random.randomDouble()) < p

    /** Chebyshev distance from a tile to an NPC's footprint (0 under it). */
    fun dist(c: CoordGrid, n: Npc): Int {
        val r = real(n.coords)
        return boxDist(c.x, c.z, r.x, r.z, r.x + n.size - 1, r.z + n.size - 1)
    }

    companion object {
        const val HIT_QUEUE = "queue.hit"
        /** About 20,000 ticks of a busy room; a stuck room stops recording rather than filling memory. */
        const val MAX_RECORDING = 40_000_000

        const val INSTANCE_CYCLE = 4
        const val ROOM_ATTEMPT_MAX = 0xffff
        /** The fade's client cycles (half a second, inside its tick) and the ticks it's given; the ticks in the lobby. */
        const val BLINK_FADE_CLIENT_CYCLES = 25
        const val BLINK_FADE_TICKS = 1
        const val BLINK_AWAY_TICKS = 1

        /**
         * Rooms whose instance tick shows over the player's head (1 to 4: the client timer's 0 is the cycle's last tick, 4),
         * so they can go in on the one they want. Sotetseg wakes on a 1.
         */
        val TIMED_ROOMS = setOf(TobRoom.NYLOCAS, TobRoom.XARPUS, TobRoom.SOTETSEG)
        val STEPS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)

        /** Zones from the player's zone to the build area's south-west corner (a 104-tile scene). */
        const val BUILD_RADIUS = 6
        const val COUNTDOWN_STEP = 2

        /** Ticks as the game prints raid times: m:ss.cc. */
        fun raidTime(ticks: Int): String {
            val cs = ticks * 60
            return "%d:%02d.%02d".format(cs / 6000, cs / 100 % 60, cs % 100)
        }

        /** Entry mode bosses: about this share of their five-player Normal hitpoints (solo; an estimate). */
        const val ENTRY_HP_PERCENT = 20

        fun boxDist(x: Int, y: Int, x0: Int, y0: Int, x1: Int, y1: Int): Int = max(max(x0 - x, x - x1).coerceAtLeast(0), max(y0 - y, y - y1).coerceAtLeast(0))

        fun sign(v: Int): Int = if (v > 0) 1 else if (v < 0) -1 else 0
    }
}

private var Player.specialEnergy by intVarp("varp.sa_energy")
