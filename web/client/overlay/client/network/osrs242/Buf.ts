// Byte and bit access for revision 242 payloads, with the "alt" byte transforms of rsprot's
// JagByteBuf: Alt1 is value+128 (or little-endian for shorts and ints), Alt2 is 0-value, Alt3 is
// 128-value, as each packet's decoder in RSProx's osrs-242 module reads them.
export class Buf {
    pos = 0;
    private bitPos = 0;

    constructor(readonly data: Uint8Array) {}

    get remaining(): number {
        return this.data.length - this.pos;
    }

    g1(): number {
        return this.data[this.pos++];
    }
    g1s(): number {
        return (this.g1() << 24) >> 24;
    }
    g1Alt1(): number {
        return (this.g1() - 128) & 0xff;
    }
    g1sAlt1(): number {
        return (((this.g1() - 128) & 0xff) << 24) >> 24;
    }
    g1Alt2(): number {
        return -this.g1() & 0xff;
    }
    g1sAlt2(): number {
        return -this.g1s();
    }
    g1Alt3(): number {
        return (128 - this.g1()) & 0xff;
    }
    g1sAlt3(): number {
        return (((128 - this.g1()) & 0xff) << 24) >> 24;
    }

    g2(): number {
        const d = this.data;
        const v = (d[this.pos] << 8) | d[this.pos + 1];
        this.pos += 2;
        return v;
    }
    g2s(): number {
        return (this.g2() << 16) >> 16;
    }
    g2Alt1(): number {
        const d = this.data;
        const v = d[this.pos] | (d[this.pos + 1] << 8);
        this.pos += 2;
        return v;
    }
    g2sAlt1(): number {
        return (this.g2Alt1() << 16) >> 16;
    }
    g2Alt2(): number {
        const s = this.g2();
        return (s & 0xff00) | (((s & 0xff) - 128) & 0xff);
    }
    g2sAlt2(): number {
        return (this.g2Alt2() << 16) >> 16;
    }
    g2Alt3(): number {
        const s = this.g2();
        return (((s >>> 8) - 128) & 0xff) | ((s & 0xff) << 8);
    }
    g2sAlt3(): number {
        return (this.g2Alt3() << 16) >> 16;
    }

    g3(): number {
        return (this.g1() << 16) | this.g2();
    }

    g3Alt1(): number {
        return this.g1() | (this.g1() << 8) | (this.g1() << 16);
    }
    g3sAlt1(): number {
        return (this.g3Alt1() << 8) >> 8;
    }
    g3Alt2(): number {
        const m = this.g3();
        return ((m & 0xff) << 8) | ((m >> 8) & 0xff) | (((m >> 16) & 0xff) << 16);
    }
    g3sAlt2(): number {
        return (this.g3Alt2() << 8) >> 8;
    }

    g4(): number {
        return ((this.g1() << 24) | (this.g1() << 16) | (this.g1() << 8) | this.g1()) | 0;
    }
    g4Alt1(): number {
        return (this.g1() | (this.g1() << 8) | (this.g1() << 16) | (this.g1() << 24)) | 0;
    }
    g4Alt2(): number {
        return ((this.g1() << 8) | this.g1() | (this.g1() << 24) | (this.g1() << 16)) | 0;
    }
    g4Alt3(): number {
        return ((this.g1() << 16) | (this.g1() << 24) | this.g1() | (this.g1() << 8)) | 0;
    }
    g8(): bigint {
        const hi = BigInt(this.g4() >>> 0);
        const lo = BigInt(this.g4() >>> 0);
        return BigInt.asIntN(64, (hi << 32n) | lo);
    }

    gSmart1or2(): number {
        return this.data[this.pos] < 128 ? this.g1() : this.g2() - 0x8000;
    }
    gSmart1or2s(): number {
        return this.data[this.pos] < 128 ? this.g1() - 64 : this.g2() - 0xc000;
    }
    gSmart1or2null(): number {
        return this.data[this.pos] < 128 ? this.g1() - 1 : this.g2() - 0x8001;
    }
    gSmart2or4(): number {
        return this.data[this.pos] & 0x80 ? this.g4() & 0x7fffffff : this.g2();
    }
    gSmart2or4null(): number {
        if (this.data[this.pos] & 0x80) return this.g4() & 0x7fffffff;
        const v = this.g2();
        return v === 32767 ? -1 : v;
    }

    gjstr(): string {
        let s = "";
        for (let b = this.g1(); b !== 0; b = this.g1()) s += String.fromCharCode(cp1252(b));
        return s;
    }
    gjstr2(): string {
        this.g1();
        return this.gjstr();
    }

    gdata(n: number): Uint8Array {
        const out = this.data.slice(this.pos, this.pos + n);
        this.pos += n;
        return out;
    }
    /** gdataAlt3: the bytes in reverse order, each less 128. */
    gdataAlt3(n: number): Uint8Array {
        const out = new Uint8Array(n);
        for (let i = n - 1; i >= 0; i--) out[i] = (this.g1() - 128) & 0xff;
        return out;
    }
    skip(n: number): void {
        this.pos += n;
    }

    startBits(): void {
        this.bitPos = this.pos * 8;
    }
    gBits(count: number): number {
        let bytePos = this.bitPos >> 3;
        let offset = 8 - (this.bitPos & 7);
        let value = 0;
        this.bitPos += count;
        for (; count > offset; offset = 8) {
            value += (this.data[bytePos++] & ((1 << offset) - 1)) << (count - offset);
            count -= offset;
        }
        if (count === offset) value += this.data[bytePos] & ((1 << offset) - 1);
        else value += (this.data[bytePos] >> (offset - count)) & ((1 << count) - 1);
        return value >>> 0;
    }
    get readableBits(): number {
        return this.data.length * 8 - this.bitPos;
    }
    endBits(): void {
        this.pos = (this.bitPos + 7) >> 3;
    }
}

/** A client packet's payload under construction, with the writing side of the same transforms. */
export class Out {
    private bytes: number[] = [];

    get length(): number {
        return this.bytes.length;
    }
    p1(v: number): this {
        this.bytes.push(v & 0xff);
        return this;
    }
    p1Alt1(v: number): this {
        return this.p1(v + 128);
    }
    p1Alt2(v: number): this {
        return this.p1(-v);
    }
    p1Alt3(v: number): this {
        return this.p1(128 - v);
    }
    p2(v: number): this {
        return this.p1(v >> 8).p1(v);
    }
    p2Alt1(v: number): this {
        return this.p1(v).p1(v >> 8);
    }
    p2Alt2(v: number): this {
        return this.p1(v >> 8).p1(v + 128);
    }
    p2Alt3(v: number): this {
        return this.p1(v + 128).p1(v >> 8);
    }
    p4(v: number): this {
        return this.p1(v >> 24).p1(v >> 16).p1(v >> 8).p1(v);
    }
    p4Alt1(v: number): this {
        return this.p1(v).p1(v >> 8).p1(v >> 16).p1(v >> 24);
    }
    p4Alt2(v: number): this {
        return this.p1(v >> 8).p1(v).p1(v >> 24).p1(v >> 16);
    }
    p3Alt2(v: number): this {
        return this.p1(v >> 16).p1(v).p1(v >> 8);
    }
    p4Alt3(v: number): this {
        return this.p1(v >> 16).p1(v >> 24).p1(v).p1(v >> 8);
    }
    pjstr(s: string): this {
        for (let i = 0; i < s.length; i++) this.p1(toCp1252(s.charCodeAt(i)));
        return this.p1(0);
    }
    pdata(data: ArrayLike<number>): this {
        for (let i = 0; i < data.length; i++) this.p1(data[i]);
        return this;
    }
    toBytes(): Uint8Array {
        return Uint8Array.from(this.bytes);
    }
}

const CP1252: Record<number, number> = {
    0x80: 0x20ac, 0x82: 0x201a, 0x83: 0x0192, 0x84: 0x201e, 0x85: 0x2026, 0x86: 0x2020, 0x87: 0x2021,
    0x88: 0x02c6, 0x89: 0x2030, 0x8a: 0x0160, 0x8b: 0x2039, 0x8c: 0x0152, 0x8e: 0x017d, 0x91: 0x2018,
    0x92: 0x2019, 0x93: 0x201c, 0x94: 0x201d, 0x95: 0x2022, 0x96: 0x2013, 0x97: 0x2014, 0x98: 0x02dc,
    0x99: 0x2122, 0x9a: 0x0161, 0x9b: 0x203a, 0x9c: 0x0153, 0x9e: 0x017e, 0x9f: 0x0178,
};
const FROM_UNICODE: Record<number, number> = Object.fromEntries(
    Object.entries(CP1252).map(([b, u]) => [u, Number(b)]),
);

function cp1252(b: number): number {
    return CP1252[b] ?? b;
}

function toCp1252(c: number): number {
    if (c < 0x80 || (c >= 0xa0 && c <= 0xff)) return c;
    return FROM_UNICODE[c] ?? 0x3f;
}
