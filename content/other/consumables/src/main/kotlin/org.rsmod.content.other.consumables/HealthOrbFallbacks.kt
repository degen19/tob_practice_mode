package org.rsmod.content.other.consumables

import jakarta.inject.Singleton
import org.rsmod.api.player.protect.ProtectedAccess

/** Cures the HP orb falls back on once the player carries no remedy, added by the modules that own them (Cure Me). */
@Singleton
class HealthOrbFallbacks {
    private val cures = ArrayList<ProtectedAccess.() -> Boolean>()

    fun add(cure: ProtectedAccess.() -> Boolean) {
        cures += cure
    }

    internal fun ProtectedAccess.cureFromFallbacks(): Boolean = cures.any { it() }
}
