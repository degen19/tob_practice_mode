package org.rsmod.api.combat.commons.styles

/**
 * Weapons whose attack range per style can't be said with the `attack_range` param (plus 2 on Longrange): each gives
 * its own range for every style. The lobby's Charged ballista uses it.
 */
public object StyleAttackRanges {
    private val ranges = HashMap<Int, (AttackStyle?) -> Int>()

    public fun register(obj: Int, range: (AttackStyle?) -> Int) {
        ranges[obj] = range
    }

    public operator fun get(obj: Int, style: AttackStyle?): Int? = ranges[obj]?.invoke(style)
}
