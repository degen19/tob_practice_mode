// Rewrites a cache so every group sits in one contiguous run of sectors, in index order (255 first).
// The browser client downloads dat2 in large ranges worked out from each group's first sector and size; a cache
// that was rebuilt in place has groups whose later sectors were appended elsewhere, which it then reads as empty.
// node web/client/scripts/defrag-cache.mjs <cache dir> <out dir>
import { mkdirSync, readFileSync, readdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";

const SECTOR = 520;
const [src, out] = process.argv.slice(2);
if (!src || !out) {
    console.error("usage: defrag-cache.mjs <cache dir> <out dir>");
    process.exit(1);
}
const dat2 = readFileSync(join(src, "main_file_cache.dat2"));
const indexes = readdirSync(src)
    .map((f) => /^main_file_cache\.idx(\d+)$/.exec(f))
    .filter(Boolean)
    .map((m) => Number(m[1]))
    .sort((a, b) => (a === 255 ? -1 : b === 255 ? 1 : a - b));

function readGroup(index, group, size, sector) {
    const data = Buffer.alloc(size);
    const large = group > 0xffff;
    const header = large ? 10 : 8;
    let read = 0;
    for (let part = 0; read < size; part++) {
        if (sector <= 0 || sector * SECTOR + header > dat2.length) throw new Error(`index ${index} group ${group}: bad sector ${sector}`);
        const at = sector * SECTOR;
        const g = large ? dat2.readUInt32BE(at) : dat2.readUInt16BE(at);
        const p = dat2.readUInt16BE(at + (large ? 4 : 2));
        const next = dat2.readUIntBE(at + (large ? 6 : 4), 3);
        const idx = dat2[at + (large ? 9 : 7)];
        if (g !== group || p !== part || idx !== index) throw new Error(`index ${index} group ${group}: sector ${sector} holds ${idx}/${g} part ${p}`);
        const n = Math.min(size - read, SECTOR - header);
        dat2.copy(data, read, at + header, at + header + n);
        read += n;
        sector = next;
    }
    return data;
}

const chunks = [Buffer.alloc(SECTOR)];
let nextSector = 1;
const newIdx = new Map();
let groups = 0;
for (const index of indexes) {
    const idx = readFileSync(join(src, `main_file_cache.idx${index}`));
    const entries = Buffer.alloc(idx.length);
    for (let group = 0; group * 6 < idx.length; group++) {
        const size = idx.readUIntBE(group * 6, 3);
        const sector = idx.readUIntBE(group * 6 + 3, 3);
        if (size === 0 || sector === 0) continue;
        const data = readGroup(index, group, size, sector);
        const large = group > 0xffff;
        const header = large ? 10 : 8;
        const per = SECTOR - header;
        const count = Math.ceil(size / per);
        const first = nextSector;
        for (let part = 0; part < count; part++) {
            const s = Buffer.alloc(SECTOR);
            const next = part === count - 1 ? 0 : first + part + 1;
            if (large) s.writeUInt32BE(group, 0);
            else s.writeUInt16BE(group, 0);
            s.writeUInt16BE(part, large ? 4 : 2);
            s.writeUIntBE(next, large ? 6 : 4, 3);
            s[large ? 9 : 7] = index;
            data.copy(s, header, part * per, Math.min(size, (part + 1) * per));
            chunks.push(s);
        }
        nextSector += count;
        entries.writeUIntBE(size, group * 6, 3);
        entries.writeUIntBE(first, group * 6 + 3, 3);
        groups++;
    }
    newIdx.set(index, entries);
}
mkdirSync(out, { recursive: true });
writeFileSync(join(out, "main_file_cache.dat2"), Buffer.concat(chunks));
for (const [index, entries] of newIdx) writeFileSync(join(out, `main_file_cache.idx${index}`), entries);
console.log(`defrag: ${groups} groups in ${indexes.length} indexes, ${dat2.length} -> ${nextSector * SECTOR} bytes`);
