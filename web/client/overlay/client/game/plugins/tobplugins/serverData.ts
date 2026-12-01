/**
 * The varps the server sends for the ToB plugins (web/runelite-plugin/SERVER_DATA.md). Their ids are the server's
 * gamevals (content/raids/tob-bloat/src/main/resources/gamevals.toml); the launcher's plugin uses the same numbers.
 */

/** tob_nylo_doom_0 .. tob_nylo_doom_15: Nylo Death Indicators' ring. */
export const NYLO_DOOM_VARPS: readonly number[] = Array.from({ length: 16 }, (_, i) => 7900 + i);

export type NyloDoom = { index: number; serial: number; revealed: boolean };

/** One doom varp: bits 0-15 the nylocas's NPC index, 16-29 a serial (never 0 once written), bit 30 a reveal. */
export function decodeNyloDoom(value: number): NyloDoom | undefined {
    const serial = (value >>> 16) & 0x3fff;
    if (serial === 0) return undefined;
    return { index: value & 0xffff, serial, revealed: (value & (1 << 30)) !== 0 };
}

/**
 * NPC indices Nylo Death Indicators has marked dead (RuneLite's NPC.setDead): Nyloer reads it as NPC.isDead(), as it
 * does in RuneLite. Empty while Nylo Death Indicators is off.
 */
export const DOOMED_NYLOS = new Set<number>();

/** tob_party_hit_0 .. tob_party_hit_7: the predicted hits' ring. */
export const PARTY_HIT_VARPS: readonly number[] = Array.from({ length: 8 }, (_, i) => 7920 + i);

export type PartyHit = { index: number; damage: number; serial: number };

/** One hit varp: bits 0-10 the attacker's player index, 11-21 the damage thrown that tick, 22-29 a serial (never 0). */
export function decodePartyHit(value: number): PartyHit | undefined {
    const serial = (value >>> 22) & 0xff;
    if (serial === 0) return undefined;
    return { index: value & 0x7ff, damage: (value >>> 11) & 0x7ff, serial };
}
