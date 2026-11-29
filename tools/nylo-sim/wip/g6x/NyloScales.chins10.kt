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

    /** The chinchompas a party of [size] brings into the room (one seat carries them). */
    fun chins(size: Int): Int = CHINS[size.coerceIn(1, BY_SIZE.keys.max())] ?: 0

    private val CHINS = HashMap<Int, Int>()

    /** The waves a party of [size] throws chinchompas in (Blert's teams of that size), or null: any. */
    fun chinWaves(size: Int): Set<Int>? {
        BY_SIZE.size
        return CHIN_WAVES[size]
    }

    private val CHIN_WAVES = HashMap<Int, Set<Int>>()

    private val BY_SIZE: Map<Int, List<Role>> by lazy {
        val text = checkNotNull(NyloScales::class.java.getResourceAsStream(FILE)) { "missing $FILE" }.bufferedReader().readText()
        val seats = HashMap<Int, MutableList<Triple<String, Char, List<NyloCrew.Weapon>>>>()
        val tiles = HashMap<Pair<Int, String>, MutableMap<Int, CoordGrid>>()
        for (line in text.lineSequence()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val f = line.split('\t')
            when (f[0]) {
                "role" -> seats.getOrPut(f[1].toInt()) { ArrayList() }.add(f[2].toInt(), Triple(f[3], f[4][0], f[5].split(',').map { NyloCrew.Weapon.valueOf(it) }))
                "chins" -> CHINS[f[1].toInt()] = f[2].toInt()
                "chinwaves" -> CHIN_WAVES[f[1].toInt()] = f[2].split(',').map { it.toInt() }.toSet()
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
