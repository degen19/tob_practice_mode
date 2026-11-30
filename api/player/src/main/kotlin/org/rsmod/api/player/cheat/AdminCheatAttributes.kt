package org.rsmod.api.player.cheat

import org.rsmod.api.attr.AttributeKey
import org.rsmod.api.player.PracticeSettings
import org.rsmod.game.entity.Player

public val ADMIN_GOD_MODE_ATTR: AttributeKey<Boolean> = AttributeKey()

public val ADMIN_MAX_HIT_ATTR: AttributeKey<Boolean> = AttributeKey()

public val HITPOINTS_KEPT_UNTIL_ATTR: AttributeKey<Int> = AttributeKey()

/**
 * Practice: hits still land and show on the player but take no hitpoints, until the map clock passes this. A room
 * renews it every tick, so it lapses on its own once the player leaves.
 */
public var Player.hitpointsKeptUntil: Int
    get() = attr[HITPOINTS_KEPT_UNTIL_ATTR] ?: -1
    set(value) {
        attr[HITPOINTS_KEPT_UNTIL_ATTR] = value
    }

public val Player.hitpointsKept: Boolean
    get() = hitpointsKeptUntil >= currentMapClock

public var Player.adminGodMode: Boolean
    get() = attr[ADMIN_GOD_MODE_ATTR] == true
    set(value) {
        if (value) {
            attr[ADMIN_GOD_MODE_ATTR] = true
        } else {
            attr.remove(ADMIN_GOD_MODE_ATTR)
        }
    }

public var Player.adminMaxHit: Boolean
    get() = PracticeSettings.alwaysMaxHitFor(this) || attr[ADMIN_MAX_HIT_ATTR] == true
    set(value) {
        if (value) {
            attr[ADMIN_MAX_HIT_ATTR] = true
        } else {
            attr.remove(ADMIN_MAX_HIT_ATTR)
        }
    }
