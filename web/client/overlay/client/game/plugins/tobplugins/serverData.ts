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

/** tob_party_spec_0 .. 7 and tob_party_spec_target_0 .. 7: the spec icons' rings, written in pairs. */
export const PARTY_SPEC_VARPS: readonly number[] = Array.from({ length: 8 }, (_, i) => 7930 + i);
export const PARTY_SPEC_TARGET_VARPS: readonly number[] = Array.from({ length: 8 }, (_, i) => 7940 + i);

export type PartySpec = { index: number; damage: number; weapon: number; serial: number };

/** A spec varp: bits 0-10 the attacker's player index, 11-21 the damage, 22-25 the weapon, 26-29 a serial. */
export function decodePartySpec(value: number): PartySpec | undefined {
    const serial = (value >>> 26) & 0xf;
    if (serial === 0) return undefined;
    return { index: value & 0x7ff, damage: (value >>> 11) & 0x7ff, weapon: (value >>> 22) & 0xf, serial };
}

/** Its target varp: bits 0-15 the NPC's index, 16-19 the same serial (undefined if it isn't that spec's). */
export function decodeSpecTarget(value: number, serial: number): number | undefined {
    return ((value >>> 16) & 0xf) === serial ? value & 0xffff : undefined;
}

/** tob_party_veng_0 .. 4: who in the room has vengeance up, each a player index + 1 (0 for none). */
export const PARTY_VENG_VARPS: readonly number[] = Array.from({ length: 5 }, (_, i) => 7950 + i);

/** The player indices the vengeance varps name. */
export function decodeVengeance(values: readonly number[]): Set<number> {
    const out = new Set<number>();
    for (const v of values) if (v > 0) out.add((v - 1) & 0x7ff);
    return out;
}

/** tob_party_ping_0 .. 7 (the tile) and tob_party_ping_from_0 .. 7 (who): tile pings' ring, written in pairs. */
export const PARTY_PING_VARPS: readonly number[] = Array.from({ length: 8 }, (_, i) => 7960 + i);
export const PARTY_PING_FROM_VARPS: readonly number[] = Array.from({ length: 8 }, (_, i) => 7970 + i);

/** `tob_ping:ping` (interface 1135, component 1: 0 is its root): the button a ping clicks. */
export const TOB_PING_COMPONENT = (1135 << 16) | 1;

export type PartyPing = { index: number; serial: number; x: number; y: number; plane: number };

/** A ping pair: the tile (bits 0-13 x, 14-27 z, 28-29 level) and who (bits 0-10 player index, 11-18 serial). */
export function decodePartyPing(tile: number, from: number): PartyPing | undefined {
    const serial = (from >>> 11) & 0xff;
    if (serial === 0) return undefined;
    return { index: from & 0x7ff, serial, x: tile & 0x3fff, y: (tile >>> 14) & 0x3fff, plane: (tile >>> 28) & 0x3 };
}

/** A scene coordinate as one of the ping button's 256 slots (a ping is op 1 on slot x, then op 2 on slot y). */
export function pingSlot(sceneCoord: number): number {
    return sceneCoord & 0xff;
}

/** RuneLite's ColorUtil.fromObject(name): a hue from Java's String.hashCode, full saturation and brightness. */
export function memberColor(name: string): number {
    let hash = 0;
    for (let i = 0; i < name.length; i++) hash = (Math.imul(hash, 31) + name.charCodeAt(i)) | 0;
    return hsbToRgb(Math.fround((hash % 360) / 360), 1, 1);
}

/** java.awt.Color.HSBtoRGB in its float arithmetic, as 0xRRGGBB. */
export function hsbToRgb(hue: number, saturation: number, brightness: number): number {
    const f32 = Math.fround;
    const v = (x: number) => Math.trunc(f32(f32(x * 255) + 0.5));
    let r = 0, g = 0, b = 0;
    if (saturation === 0) {
        r = g = b = v(brightness);
    } else {
        const h = f32(f32(hue - f32(Math.floor(hue))) * 6);
        const f = f32(h - f32(Math.floor(h)));
        const p = f32(brightness * f32(1 - saturation));
        const q = f32(brightness * f32(1 - f32(saturation * f)));
        const t = f32(brightness * f32(1 - f32(saturation * f32(1 - f))));
        switch (Math.trunc(h)) {
            case 0: r = v(brightness); g = v(t); b = v(p); break;
            case 1: r = v(q); g = v(brightness); b = v(p); break;
            case 2: r = v(p); g = v(brightness); b = v(t); break;
            case 3: r = v(p); g = v(q); b = v(brightness); break;
            case 4: r = v(t); g = v(p); b = v(brightness); break;
            case 5: r = v(brightness); g = v(p); b = v(q); break;
        }
    }
    return (r << 16) | (g << 8) | b;
}

/** tob_room_attempt: changes each time the room starts over (Restart room, or put back after a death). */
export const ROOM_ATTEMPT_VARP = 7980;

/** Notices `tob_room_attempt` changing: true once per new attempt, never on the first read. */
export class RoomAttemptWatch {
    private last: number | undefined;

    changed(client: unknown): boolean {
        const value = (client as any).varManager?.getVarp?.(ROOM_ATTEMPT_VARP) | 0;
        const was = this.last;
        this.last = value;
        return was !== undefined && was !== value;
    }

    forget(): void {
        this.last = undefined;
    }
}
