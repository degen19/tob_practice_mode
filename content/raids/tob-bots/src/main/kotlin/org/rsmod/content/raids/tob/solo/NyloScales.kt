package org.rsmod.content.raids.tob.solo

import org.rsmod.map.CoordGrid

/**
 * The Nylocas roles of each party size (`tob/nylo_scales.tsv`, written by the sim's `export_scales.js` from Blert's 50
 * fastest rooms of each size): seat by seat, a role's key (its weights in [NyloPolicy]), the style it favours, the
 * weapons it swings and the tile it covers each wave's lane from.
 */
object NyloScales {
    class Role(val key: String, val style: Char, val kit: List<NyloCrew.Weapon>, val prefires: List<CoordGrid>) {
        fun gear(weapon: NyloCrew.Weapon): GearSet =
            when (weapon) {
                NyloCrew.Weapon.Ayak -> NyloLoadout.ayak(style)
                NyloCrew.Weapon.Tome, NyloCrew.Weapon.TomeSpec -> NyloLoadout.tome(style)
                else -> weapon.set
            }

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

    /** Blert's tome special for a party: [seat] throws it at wave [wave]'s big from [lane], [age] ticks after it spawns, from [x], [z] (room-local). */
    class TomeSpec(val seat: String, val wave: Int, val lane: String, val age: Int, val x: Int, val z: Int)

    fun tomeSpec(size: Int): TomeSpec? {
        BY_SIZE.size
        return TOME_SPECS[size]
    }

    private val TOME_SPECS = HashMap<Int, TomeSpec>()

    /** The Dinh's model's weights by feature name (NyloCrew.dinhChance), and the chance a party of [size] throws it at. */
    fun dinhWeights(size: Int): Map<String, Double> {
        BY_SIZE.size
        return if (size == 3 && DINH3_WEIGHTS.isNotEmpty()) DINH3_WEIGHTS else DINH_WEIGHTS
    }

    fun dinhAt(size: Int): Double? {
        BY_SIZE.size
        return DINH_AT[size]
    }

    private val DINH_WEIGHTS = HashMap<String, Double>()
    private val DINH3_WEIGHTS = HashMap<String, Double>()
    private val DINH_AT = HashMap<Int, Double>()

    private val BY_SIZE: Map<Int, List<Role>> by lazy {
        val text = checkNotNull(NyloScales::class.java.getResourceAsStream(FILE)) { "missing $FILE" }.bufferedReader().readText()
        val seats = HashMap<Int, MutableList<Triple<String, Char, List<NyloCrew.Weapon>>>>()
        val tiles = HashMap<Pair<Int, String>, MutableMap<Int, CoordGrid>>()
        for (line in text.lineSequence()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val f = line.split('\t')
            when (f[0]) {
                "role" -> seats.getOrPut(f[1].toInt()) { ArrayList() }.add(f[2].toInt(), Triple(f[3], f[4][0], f[5].split(',').map { NyloCrew.Weapon.valueOf(it) }))
                "tomespec" -> TOME_SPECS[f[1].toInt()] = TomeSpec(f[2], f[3].toInt(), f[4], f[5].toInt(), f[6].toInt(), f[7].toInt())
                "dinh" -> DINH_WEIGHTS[f[1]] = f[2].toDouble()
                "dinh3" -> DINH3_WEIGHTS[f[1]] = f[2].toDouble()
                "dinhat" -> DINH_AT[f[1].toInt()] = f[2].toDouble()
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
