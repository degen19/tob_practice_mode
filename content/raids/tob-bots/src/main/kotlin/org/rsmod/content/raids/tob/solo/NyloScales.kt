package org.rsmod.content.raids.tob.solo

import org.rsmod.map.CoordGrid

/**
 * The Nylocas roles of each party size (`tob/nylo_scales.tsv`, written by the sim's `export_scales.js` from Blert's 50
 * fastest rooms of each size): seat by seat, a role's key (its weights in [NyloPolicy]), the style it favours, the
 * weapons it swings and the tile it covers each wave's lane from.
 */
object NyloScales {
    class Role(val key: String, val style: Char, val kit: List<NyloCrew.Weapon>, val prefires: List<CoordGrid>) {
        fun gear(weapon: NyloCrew.Weapon): GearSet = if (weapon == NyloCrew.Weapon.Ayak) NyloLoadout.ayak(style) else weapon.set

        val sets: List<GearSet>
            get() = kit.map(::gear).distinct()
    }

    const val FILE = "/tob/nylo_scales.tsv"

    /** The seat a bot playing [role] takes: its gear's style, its spellbook's runes. */
    fun seatRole(role: Role): NyloRole =
        when {
            role.key == "F" -> NyloRole.Freezer
            role.style == 'G' -> NyloRole.Mage
            role.style == 'M' -> NyloRole.Melee
            else -> NyloRole.Ranger
        }

    /** Seat by seat, the roles of a party of [size]. */
    fun roles(size: Int): List<Role> = BY_SIZE.getValue(size.coerceIn(1, BY_SIZE.keys.max()))

    private val BY_SIZE: Map<Int, List<Role>> by lazy {
        val text = checkNotNull(NyloScales::class.java.getResourceAsStream(FILE)) { "missing $FILE" }.bufferedReader().readText()
        val seats = HashMap<Int, MutableList<Triple<String, Char, List<NyloCrew.Weapon>>>>()
        val tiles = HashMap<Pair<Int, String>, MutableMap<Int, CoordGrid>>()
        for (line in text.lineSequence()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val f = line.split('\t')
            when (f[0]) {
                "role" -> seats.getOrPut(f[1].toInt()) { ArrayList() }.add(f[2].toInt(), Triple(f[3], f[4][0], f[5].split(',').map { NyloCrew.Weapon.valueOf(it) }))
                "prefire" -> tiles.getOrPut(f[1].toInt() to f[2]) { HashMap() }[f[3].toInt()] = CoordGrid(f[4].toInt(), f[5].toInt(), 0)
            }
        }
        seats.mapValues { (size, roles) ->
            roles.map { (key, style, kit) ->
                val byWave = tiles.getValue(size to key)
                Role(key, style, kit, (1..byWave.keys.max()).map { byWave.getValue(it) })
            }
        }
    }
}
