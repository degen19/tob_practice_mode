import type {
    NpcInfoFrame,
    NpcMovement,
    NpcSpawn,
    NpcSpotAnimUpdate,
    NpcUpdateBlock,
} from "../../game/sync/NpcUpdateDecoder";
import type { HealthBarUpdate, HitsplatUpdate } from "../../game/sync/PlayerSyncTypes";
import { PLAYER_INDEX_OFFSET } from "../../rs/interaction/InteractionIndex";
import { npcOpMasks } from "../../game/NpcOpMasks";
import { Buf } from "./Buf";

const NPC_TURN_ANGLES = [768, 1024, 1280, 512, 1536, 256, 0, 1792];
const TYPE_BITS = [12, 14, 17, 24];
const SPAWN_CYCLE_BITS = [18, 19, 20, 32];
/** 242 NPC steps count from north-west; TSPS's movement code counts from south-west, as players do. */
const NPC_TO_PLAYER_DIRECTION = [5, 6, 7, 3, 4, 0, 1, 2];
const CRAWL = 0;
const WALK = 1;
const RUN = 2;
const NO_INDEX = 0xffff;

const EXTENDED_SHORT = 0x4;
const EXTENDED_MEDIUM = 0x400;
const EXTENDED_INT = 0x200000;
const SPOTANIM = 0x1;
const SEQUENCE = 0x2;
const FREEZE = 0x8;
const SAY = 0x10;
const FACING = 0x20;
const LEGACY_3 = 0x40;
const TRANSFORMATION = 0x80;
const TINTING = 0x100;
const NAME_CHANGE = 0x200;
const EXACT_MOVE = 0x800;
const TRANSPARENCY = 0x1000;
const BODY_CUSTOMISATION_V4 = 0x2000;
const LEVEL_CHANGE = 0x4000;
const OPS = 0x8000;
const BODY_CUSTOMISATION_V2 = 0x10000;
const LEGACY_SPOTANIM = 0x20000;
const HEADICON_CUSTOMISATION = 0x40000;
const LEGACY_SHORT_BYTE = 0x80000;
const HEAD_CUSTOMISATION = 0x100000;
const HITMARKS = 0x400000;
const BAS_CHANGE = 0x800000;
const HEADBARS = 0x1000000;
const BODY_CUSTOMISATION_V3 = 0x2000000;

const ENTITY_NPC = 1;
const ENTITY_PLAYER = 2;
const PLAYER_TARGET_OFFSET = PLAYER_INDEX_OFFSET;

export type NpcTypeSizes = (typeId: number) => { recolours: number; retextures: number };

/**
 * Revision 242 NPC_INFO_SMALL_V6 / NPC_INFO_LARGE_V6, decoded straight into TSPS's NpcInfoFrame.
 * Bit codes and block order follow RSProx's osrs-242 NpcInfoClient.
 */
export class NpcInfo242 {
    private indices: number[] = [];
    private readonly types = new Map<number, number>();
    private readonly tiles = new Map<number, { x: number; z: number }>();

    constructor(private readonly typeSizes: NpcTypeSizes) {}

    reset(): void {
        this.indices = [];
        this.types.clear();
        this.tiles.clear();
    }

    decode(data: Uint8Array, large: boolean, origin: { x: number; z: number; level: number }, clientCycle: number): NpcInfoFrame {
        const buf = new Buf(data);
        const spawns: NpcSpawn[] = [];
        const removals: number[] = [];
        const movements: NpcMovement[] = [];
        const extended: number[] = [];
        const next: number[] = [];

        buf.startBits();
        const count = buf.gBits(8);
        if (count > this.indices.length) throw new RangeError(`npc info: ${count} npcs, ${this.indices.length} known`);
        for (let i = count; i < this.indices.length; i++) removals.push(this.indices[i]);
        for (let i = 0; i < count; i++) {
            const index = this.indices[i];
            if (buf.gBits(1) === 0) {
                next.push(index);
                continue;
            }
            const type = buf.gBits(2);
            if (type === 3) {
                removals.push(index);
                continue;
            }
            next.push(index);
            if (type === 0) {
                extended.push(index);
                continue;
            }
            const directions: number[] = [];
            let traversal = WALK;
            if (type === 1) {
                directions.push(buf.gBits(3));
            } else if (buf.gBits(1) === 1) {
                directions.push(buf.gBits(3), buf.gBits(3));
                traversal = RUN;
            } else {
                directions.push(buf.gBits(3));
                traversal = CRAWL;
            }
            if (buf.gBits(1) === 1) extended.push(index);
            this.step(index, directions);
            movements.push({
                npcId: index,
                directions: directions.map((d) => NPC_TO_PLAYER_DIRECTION[d]),
                traversals: directions.map(() => traversal),
            });
        }
        while (buf.readableBits >= 16 + 12) {
            const index = buf.gBits(16);
            if (index === NO_INDEX) break;
            const deltaX = delta(buf, large);
            const angle = NPC_TURN_ANGLES[buf.gBits(3)];
            const hasExtended = buf.gBits(1) === 1;
            const typeId = buf.gBits(TYPE_BITS[buf.gBits(2)]);
            if (buf.gBits(1) === 1) buf.gBits(SPAWN_CYCLE_BITS[buf.gBits(2)]);
            const jump = buf.gBits(1) === 1;
            const deltaZ = delta(buf, large);
            const removedNow = removals.indexOf(index);
            if (removedNow >= 0 && this.types.get(index) === typeId) removals.splice(removedNow, 1);
            const x = origin.x + deltaX;
            const z = origin.z + deltaZ;
            this.types.set(index, typeId);
            this.tiles.set(index, { x, z });
            npcOpMasks.delete(index);
            spawns.push({ npcId: index, typeId, tileX: x, tileY: z, level: origin.level, rot: angle, teleport: jump, worldViewId: -1 });
            next.push(index);
            if (hasExtended) extended.push(index);
        }
        buf.endBits();

        const updateBlocks = new Map<number, NpcUpdateBlock>();
        for (const index of extended) updateBlocks.set(index, this.readBlocks(buf, index, clientCycle));
        if (buf.remaining !== 0) throw new RangeError(`npc info: ${buf.remaining} bytes left over`);

        for (const index of removals) {
            if (next.includes(index)) continue;
            this.types.delete(index);
            this.tiles.delete(index);
        }
        this.indices = next;
        return { spawns, removals, movements, updateBlocks, localNpcIds: next.slice() };
    }

    private step(index: number, directions: number[]): void {
        const tile = this.tiles.get(index);
        if (!tile) return;
        for (const d of directions) {
            tile.x += d === 0 || d === 3 || d === 5 ? -1 : d === 2 || d === 4 || d === 7 ? 1 : 0;
            tile.z += d <= 2 ? 1 : d >= 5 ? -1 : 0;
        }
    }

    private readBlocks(buf: Buf, index: number, clientCycle: number): NpcUpdateBlock {
        let flags = buf.g1();
        if (flags & EXTENDED_SHORT) flags += buf.g1() << 8;
        if (flags & EXTENDED_MEDIUM) flags += buf.g1() << 16;
        if (flags & EXTENDED_INT) flags += buf.g1() << 24;
        let typeId = this.types.get(index) ?? -1;
        const block: NpcUpdateBlock = {};

        if (flags & HEADICON_CUSTOMISATION) {
            const mask = buf.g1Alt2();
            const icons: Array<{ archiveId: number; spriteId: number }> = [];
            for (let i = 0; i < 8; i++) {
                if ((mask & (1 << i)) === 0) continue;
                const archiveId = buf.gSmart2or4null();
                const spriteId = buf.gSmart1or2null();
                if (archiveId >= 0) icons.push({ archiveId, spriteId });
            }
            block.headIcons = icons;
        }
        if (flags & SPOTANIM) {
            const spots: NpcSpotAnimUpdate[] = [];
            for (let n = buf.g1Alt3(); n > 0; n--) {
                const slot = buf.g1Alt3();
                const id = buf.g2Alt3();
                const heightAndDelay = buf.g4Alt2();
                buf.g1Alt2();
                spots.push({ slot, id: id === 0xffff ? -1 : id, height: heightAndDelay >>> 16, delayCycles: heightAndDelay & 0xffff });
            }
            block.spotAnims = spots;
        }
        if (flags & HITMARKS) {
            const hits: HitsplatUpdate[] = [];
            for (let n = buf.g1Alt3(); n > 0; n--) {
                const type = buf.gSmart1or2();
                const damage = buf.gSmart1or2();
                const delayCycles = buf.gSmart1or2();
                buf.gSmart1or2();
                hits.push({ type, damage, type2: -1, damage2: -1, delayCycles });
            }
            block.hitsplats = hits;
        }
        if (flags & SEQUENCE) {
            const id = buf.g2();
            block.seq = { id: id === 0xffff ? -1 : id, delay: buf.g1() };
        }
        if (flags & TRANSPARENCY) {
            const startCycle = clientCycle + buf.g2sAlt2();
            const endCycle = clientCycle + buf.g2sAlt2();
            const from = buf.g1sAlt1();
            const to = buf.g1sAlt1();
            const useStart = buf.g1Alt2() === 1;
            block.transparency = { startCycle, endCycle, from: useStart ? from & 0xff : -1, to: to & 0xff };
        }
        if (flags & HEAD_CUSTOMISATION) this.skipModelCustomisation(buf, typeId, true);
        if (flags & BODY_CUSTOMISATION_V3) skipBodyCustomisationV3(buf);
        if (flags & HEADBARS) {
            const bars: HealthBarUpdate[] = [];
            for (let n = buf.g1(); n > 0; n--) {
                const id = buf.gSmart1or2();
                const endTime = buf.gSmart1or2();
                if (endTime === 0x7fff) {
                    bars.push({ id, cycle: clientCycle, health: 0, health2: 0, cycleOffset: 0, removed: true });
                    continue;
                }
                const startTime = buf.gSmart1or2();
                const health = buf.g1Alt1();
                const health2 = endTime > 0 ? buf.g1Alt3() : health;
                bars.push({ id, cycle: clientCycle + startTime, health, health2, cycleOffset: endTime });
            }
            block.healthBars = bars;
        }
        if (flags & SAY) block.say = buf.gjstr();
        if (flags & NAME_CHANGE) buf.gjstr();
        if (flags & FACING) readFacing(buf, block);
        if (flags & TINTING) {
            const start = buf.g2Alt2();
            const end = buf.g2();
            const hue = buf.g1Alt2();
            const sat = buf.g1Alt3();
            const lum = buf.g1Alt2();
            const amount = buf.g1Alt3();
            block.colorOverride = { startCycle: clientCycle + start, endCycle: clientCycle + end, hue, sat, lum, amount };
        }
        if (flags & FREEZE) {
            buf.g2Alt3();
            buf.g2Alt1();
            buf.g1();
        }
        if (flags & LEGACY_3) buf.skip(3);
        if (flags & OPS) npcOpMasks.set(index, buf.g1Alt1());
        if (flags & TRANSFORMATION) {
            typeId = buf.g2Alt2();
            this.types.set(index, typeId);
            block.transform = typeId;
        }
        if (flags & BODY_CUSTOMISATION_V2) this.skipModelCustomisation(buf, typeId, false);
        if (flags & EXACT_MOVE) {
            const startDeltaX = buf.g1sAlt3();
            const startDeltaY = buf.g1s();
            const endDeltaX = buf.g1sAlt2();
            const endDeltaY = buf.g1sAlt3();
            const startCycle = clientCycle + buf.g2Alt1();
            const endCycle = clientCycle + buf.g2();
            const direction = buf.g2();
            block.exactMove = { startDeltaX, startDeltaY, endDeltaX, endDeltaY, startCycle, endCycle, direction };
        }
        if (flags & BAS_CHANGE) {
            const mask = buf.g4();
            const anims: Array<{ slot: number; seqId: number }> = [];
            const read = [
                () => buf.g2Alt3(), () => buf.g2Alt1(), () => buf.g2Alt2(), () => buf.g2Alt1(), () => buf.g2Alt3(),
                () => buf.g2Alt2(), () => buf.g2Alt3(), () => buf.g2Alt1(), () => buf.g2Alt1(), () => buf.g2(),
                () => buf.g2Alt3(), () => buf.g2(), () => buf.g2(), () => buf.g2(), () => buf.g2Alt3(),
            ];
            const values = read.map((r, i) => ((mask & (1 << i)) !== 0 ? r() : undefined));
            const [turnLeft, turnRight, walk] = values;
            const ready = values[14];
            if (ready !== undefined) anims.push({ slot: 0, seqId: ready });
            if (walk !== undefined) anims.push({ slot: 1, seqId: walk });
            if (turnLeft !== undefined) anims.push({ slot: 2, seqId: turnLeft });
            if (turnRight !== undefined) anims.push({ slot: 3, seqId: turnRight });
            block.baseAnimations = anims;
        }
        if (flags & LEGACY_SHORT_BYTE) {
            buf.g2();
            buf.g1();
        }
        if (flags & BODY_CUSTOMISATION_V4) skipBodyCustomisationV4(buf);
        if (flags & LEGACY_SPOTANIM) buf.g1();
        if (flags & LEVEL_CHANGE) buf.g4Alt2();
        return block;
    }

    private skipModelCustomisation(buf: Buf, typeId: number, head: boolean): void {
        const flag = head ? buf.g1Alt2() : buf.g1Alt2();
        if (flag & 0x1) return;
        if (flag & 0x2) buf.skip((head ? buf.g1Alt2() : buf.g1Alt1()) * 4);
        const sizes = flag & 0xc ? this.typeSizes(typeId) : { recolours: 0, retextures: 0 };
        if (flag & 0x4) buf.skip(sizes.recolours * 2);
        if (flag & 0x8) buf.skip(sizes.retextures * 2);
        if (flag & 0x10) buf.g1();
    }
}

function delta(buf: Buf, large: boolean): number {
    if (large) {
        const d = buf.gBits(8);
        return d > 127 ? d - 256 : d;
    }
    const d = buf.gBits(6);
    return d > 31 ? d - 64 : d;
}

function readFacing(buf: Buf, block: NpcUpdateBlock): void {
    const flag = buf.g1Alt1();
    const kind = (flag >>> 3) & 0x7;
    const instant = ((flag >>> 6) & 0x1) === 1;
    if (kind === 0) {
        const type = buf.gSmart1or2();
        const index = buf.gSmart2or4null();
        const fallbackAngle = buf.gSmart1or2();
        if (type === ENTITY_NPC && index >= 0) block.faceEntity = index;
        else if (type === ENTITY_PLAYER && index >= 0) block.faceEntity = index + PLAYER_TARGET_OFFSET;
        else {
            block.faceEntity = -1;
            if (fallbackAngle > 0) block.faceAngle = { angle: fallbackAngle & 2047, instant };
        }
    } else if (kind === 1) {
        const x = buf.gSmart1or2();
        const z = buf.gSmart1or2();
        const sizes = buf.gSmart1or2();
        block.faceTile = { x, y: z, sizeX: sizes & 0xf, sizeY: (sizes >> 4) & 0xf };
    } else if (kind === 2) {
        block.faceAngle = { angle: buf.gSmart1or2() & 2047, instant };
    } else {
        block.faceEntity = -1;
    }
}

function skipBodyCustomisationV3(buf: Buf): void {
    const flag = buf.g1();
    if (flag & 0x1) return;
    if (flag & 0x2) buf.skip(buf.g1() * 4);
    if (flag & 0x4) buf.skip(buf.g1Alt1() * 2);
    if (flag & 0x8) buf.skip(buf.g1Alt1() * 2);
    if (flag & 0x20) {
        buf.g1Alt3();
        buf.skip(buf.g1Alt3() * 2);
    }
}

function skipBodyCustomisationV4(buf: Buf): void {
    const flag = buf.g1Alt1();
    if (flag & 0x1) return;
    if (flag & 0x2) buf.skip(buf.g1() * 4);
    if (flag & 0x4) {
        let recolAll = -1;
        if (buf.g1Alt1() === 1) recolAll = buf.g2Alt2();
        if (recolAll === -1 || recolAll === 65535) buf.skip(buf.g1Alt1() * 2);
    }
    if (flag & 0x8) buf.skip(buf.g1Alt1() * 2);
    if (flag & 0x20) {
        buf.g1Alt3();
        buf.skip(buf.g1Alt3() * 2);
    }
}
