package org.rsmod.content.raids.tob.solo

/**
 * A Maiden procedure from the team builder's specs-only mode, set with `::maidenplan <code>` for testing: per role,
 * the opening line for line, then only the specs for the 70s, 50s and 30s. [lists] keeps each role's built-in lists
 * and swaps only their specs for the plan's, so the freezes and DPS lines stay the backend's.
 *
 * The code fits one chat line: seats split by `,`, each `<role><spec><lb>.<opening>.<70s>.<50s>.<30s>`, one letter a
 * move ([MOVES]). Roles: f north freezer, m south freezer (a trio's mage), r ranger, e melee. Spec: a 100%, b 95%. All lowercase: the
 * server lowercases everything typed after `::`.
 */
class MaidenProcedure(val seats: Map<NyloRole, Seat>) {
    class Seat(val opening: List<String>, val specs: List<List<String>>, val startSpec: Int, val lbCycles: Int)

    fun lists(role: NyloRole, defaults: List<List<String>>): List<List<String>> {
        val seat = seats[role] ?: return defaults
        return defaults.mapIndexed { phase, base ->
            if (phase == 0) return@mapIndexed seat.opening.ifEmpty { base }
            val at = base.indexOfFirst { it in SPEC_LINES }.takeIf { it >= 0 } ?: (base.size - 1).coerceAtLeast(0)
            val kept = base.filter { it !in SPEC_LINES }.toMutableList()
            val specs = seat.specs.getOrElse(phase - 1) { emptyList() }
            kept.addAll(at.coerceAtMost(kept.size), if ("tdin" in specs) specs + "tdin2" else specs)
            kept
        }
    }

    companion object {
        val MOVES = mapOf('t' to "tbr", 'a' to "tba", 'x' to "ax", 'r' to "ralos", 'z' to "zcbs", 'b' to "bp", 'm' to "maul", 's' to "scythe", 'c' to "claws", 'd' to "tdin", 'u' to "surge")
        val ROLES = mapOf('f' to NyloRole.Freezer, 'm' to NyloRole.Mage, 'r' to NyloRole.Ranger, 'e' to NyloRole.Melee)

        /**
         * The built-in lists' spec lines, swapped out for the plan's. A bulwark spec brings back the backend's second
         * one (after any surge), which it only does when it comes; `qspec`, a four's ranger picking its own spec, stays.
         */
        val SPEC_LINES = setOf("maul", "ralos", "zcbs", "claws", "tdin", "tdin2", "dinhs", "surge")

        /** The procedure in [code], or why it can't be read. */
        fun parse(code: String): Result<MaidenProcedure> = runCatching {
            val seats = LinkedHashMap<NyloRole, Seat>()
            for (raw in code.trim().lowercase().split(',').filter { it.isNotBlank() }) {
                val parts = raw.trim().split('.')
                require(parts.size == 5) { "Each seat needs 5 parts split by dots: $raw" }
                val head = parts[0]
                require(head.length == 3) { "A seat starts with role, spec and LB cycles, like Fa0: $head" }
                val role = ROLES[head[0]] ?: error("Unknown role '${head[0]}' (f, m, r or e)")
                val spec = when (head[1]) { 'a' -> 100; 'b' -> 95; else -> error("Starting spec is a (100%) or b (95%): ${head[1]}") }
                val lb = head[2].digitToIntOrNull()?.takeIf { it in 0..5 } ?: error("LB cycles are 0 to 5: ${head[2]}")
                fun moves(s: String) = s.map { c -> MOVES[c] ?: error("Unknown move '$c'") }
                require(role !in seats) { "Two seats with the same role: ${head[0]}" }
                seats[role] = Seat(moves(parts[1]), parts.drop(2).map(::moves), spec, lb)
            }
            require(seats.isNotEmpty()) { "The code has no seats." }
            MaidenProcedure(seats)
        }
    }
}

/** The procedure the next bot Maidens use (set by `::maidenplan`); null: the built-in one. */
object MaidenProcedureOverride {
    @Volatile var active: MaidenProcedure? = null
    @Volatile var code: String? = null
}
