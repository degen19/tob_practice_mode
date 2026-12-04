package org.rsmod.content.raids.tob.solo

import jakarta.inject.Inject
import org.rsmod.api.enums.NamedEnums.tob_special_counter_weapons
import org.rsmod.api.npc.hit.NpcHitQueueHook
import org.rsmod.game.entity.Npc
import org.rsmod.game.hit.HitBuilder

/** Predicted hits: a hit a raider (or bot) queues on a room's NPC counts toward what that raider threw this tick. */
class PartyHits @Inject constructor(private val raids: SoloRaids) : NpcHitQueueHook {
    override fun queued(npc: Npc, hit: HitBuilder) {
        val room = raids.forNpc(npc) ?: return
        val attacker = room.attacker(hit) ?: return
        room.thrownBy(attacker, hit.damage, npc)
    }
}

/** tob_party_hit_0 .. 7: the predicted hits' ring (web/runelite-plugin/SERVER_DATA.md). */
internal val PARTY_HIT_VARPS =
    listOf(
        "varp.tob_party_hit_0", "varp.tob_party_hit_1", "varp.tob_party_hit_2", "varp.tob_party_hit_3",
        "varp.tob_party_hit_4", "varp.tob_party_hit_5", "varp.tob_party_hit_6", "varp.tob_party_hit_7",
    )
internal const val PARTY_HIT_SERIAL_MAX = 0xff
internal const val PARTY_HIT_DAMAGE_MAX = 0x7ff

/** tob_party_spec_0 .. 7 and their targets: the spec icons' ring (web/runelite-plugin/SERVER_DATA.md). */
internal val PARTY_SPEC_VARPS =
    listOf(
        "varp.tob_party_spec_0", "varp.tob_party_spec_1", "varp.tob_party_spec_2", "varp.tob_party_spec_3",
        "varp.tob_party_spec_4", "varp.tob_party_spec_5", "varp.tob_party_spec_6", "varp.tob_party_spec_7",
    )
internal val PARTY_SPEC_TARGET_VARPS =
    listOf(
        "varp.tob_party_spec_target_0", "varp.tob_party_spec_target_1", "varp.tob_party_spec_target_2",
        "varp.tob_party_spec_target_3", "varp.tob_party_spec_target_4", "varp.tob_party_spec_target_5",
        "varp.tob_party_spec_target_6", "varp.tob_party_spec_target_7",
    )
internal const val PARTY_SPEC_SERIAL_MAX = 0xf

/** Obj id to its weapon's index in RuneLite's Special Attack Counter (enum.tob_special_counter_weapons). */
internal val SPECIAL_COUNTER_WEAPONS: Map<Int, Int> by lazy {
    tob_special_counter_weapons.backing.entries.associate { it.key.id to checkNotNull(it.value) }
}

/** tob_party_veng_0 .. 4: who in the room has vengeance up (SERVER_DATA.md). */
internal val PARTY_VENG_VARPS =
    listOf("varp.tob_party_veng_0", "varp.tob_party_veng_1", "varp.tob_party_veng_2", "varp.tob_party_veng_3", "varp.tob_party_veng_4")

/** tob_party_ping_0 .. 7 (the tile) and tob_party_ping_from_0 .. 7 (who, and a serial): tile pings' ring. */
internal val PARTY_PING_VARPS = listOf(
    "varp.tob_party_ping_0", "varp.tob_party_ping_1", "varp.tob_party_ping_2", "varp.tob_party_ping_3",
    "varp.tob_party_ping_4", "varp.tob_party_ping_5", "varp.tob_party_ping_6", "varp.tob_party_ping_7",
)
internal val PARTY_PING_FROM_VARPS = listOf(
    "varp.tob_party_ping_from_0", "varp.tob_party_ping_from_1", "varp.tob_party_ping_from_2", "varp.tob_party_ping_from_3",
    "varp.tob_party_ping_from_4", "varp.tob_party_ping_from_5", "varp.tob_party_ping_from_6", "varp.tob_party_ping_from_7",
)
internal const val PARTY_PING_SERIAL_MAX = 0xff
