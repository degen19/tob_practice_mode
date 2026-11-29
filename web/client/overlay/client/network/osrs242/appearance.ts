import { Buf, Out } from "./Buf";

const SLOTS = 12;
const COLOURS = 5;
const ANIMS = 7;
const NPC_TRANSFORM = 0xffff;
const NO_CUSTOMISATION = 0x8000;

/**
 * A 242 appearance block (RSProx's decodeAppearance) rewritten in the layout TSPS's
 * AppearanceDecoder reads. Obj customisations have no place in that layout and are dropped.
 */
export function encodeTspsAppearance(buf: Buf): { payload: Uint8Array; nameExtras: [string, string, string] } {
    const out = new Out();
    out.p1(buf.g1s()).p1(buf.g1s()).p1(buf.g1s());
    let transformed = false;
    for (let i = 0; i < SLOTS; i++) {
        const hi = buf.g1();
        if (hi === 0) {
            out.p1(0);
            continue;
        }
        const value = (hi << 8) | buf.g1();
        out.p2(value);
        if (i === 0 && value === NPC_TRANSFORM) {
            out.p2(buf.g2());
            transformed = true;
            break;
        }
    }
    for (let i = 0; i < SLOTS; i++) {
        const hi = buf.g1();
        const value = hi === 0 ? 0 : (hi << 8) | buf.g1();
        if (transformed) continue;
        if (value === 0) out.p1(0);
        else out.p2(value);
    }
    for (let i = 0; i < COLOURS; i++) out.p1(buf.g1());
    for (let i = 0; i < ANIMS; i++) out.p2(buf.g2());
    out.pjstr(buf.gjstr());
    out.p1(buf.g1());
    out.p2(buf.g2());
    out.p1(buf.g1());
    const customised = buf.g2();
    if (customised > 0 && customised !== NO_CUSTOMISATION) {
        for (let i = 0; i < SLOTS; i++) {
            if (((customised >> (SLOTS - i)) & 1) === 0) continue;
            const flag = buf.g1();
            if (flag & 0x1) buf.skip(buf.g1() * 3);
            if (flag & 0x2) buf.skip(buf.g1() * 3);
            if (flag & 0x10) buf.skip(3);
            if (flag & 0x4) buf.skip(8);
            if (flag & 0x8) buf.skip(8);
        }
    }
    out.p2(0);
    const nameExtras: [string, string, string] = [buf.gjstr(), buf.gjstr(), buf.gjstr()];
    for (const s of nameExtras) out.pjstr(s);
    out.p1(buf.g1s());
    return { payload: out.toBytes(), nameExtras };
}
