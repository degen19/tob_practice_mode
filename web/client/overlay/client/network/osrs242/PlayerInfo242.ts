import { normalizePublicChatTextOsrs } from "../../rs/chat/ChatText";
import { directionToDelta, runDirectionToDelta, type MovementDirection } from "../../common/Direction";
import { getPlayerSyncHuffman } from "../../game/sync/HuffmanProvider";
import { PlayerSyncContext, type PlayerSyncState } from "../../game/sync/PlayerSyncContext";
import type {
    ChatUpdate,
    HealthBarUpdate,
    HitsplatUpdate,
    PlayerMovementEvent,
    PlayerSpawnEvent,
    PlayerSyncFrame,
    PlayerUpdateBlock,
    SpotAnimationUpdate,
} from "../../game/sync/PlayerSyncTypes";
import { PLAYER_INDEX_OFFSET } from "../../rs/interaction/InteractionIndex";
import { Buf } from "./Buf";
import { encodeTspsAppearance } from "./appearance";

const SCENE_SIZE = 104;
const TELEPORT_SPEED = 127;

const EXTENDED_SHORT = 0x4;
const EXTENDED_MEDIUM = 0x1000;
const FACE = 0x1;
const PLAYER_RESET = 0x2;
const SPOTANIM = 0x8;
const SEQUENCE = 0x10;
const LEGACY_CHAT = 0x20;
const APPEARANCE = 0x40;
const SAY = 0x80;
const TEMP_MOVE_SPEED = 0x100;
const MOVE_SPEED = 0x200;
const CHAT = 0x800;
const EXACT_MOVE = 0x2000;
const NAME_EXTRAS = 0x4000;
const TINTING = 0x8000;
const TRANSPARENCY = 0x10000;
const UNUSED_BYTE = 0x20000;
const FREEZE = 0x40000;
const HEADBARS = 0x80000;
const HITMARKS = 0x100000;

const ENTITY_NPC = 1;
const ENTITY_PLAYER = 2;
const PLAYER_TARGET_OFFSET = PLAYER_INDEX_OFFSET;

const sub = (tile: number) => (tile << 7) + 64;

/**
 * Revision 242 PLAYER_INFO, decoded straight into TSPS's PlayerSyncFrame. The bit codes and the
 * update-block order follow RSProx's osrs-242 PlayerInfoClient; the movement events follow what
 * TSPS's own decoder emits for the same moves, so PlayerSyncManager plays them the same way.
 */
export class PlayerInfo242 {
    readonly context = new PlayerSyncContext();
    private pendingLocalSnap = false;

    /** The player-info block REBUILD_NORMAL carries at login: our absolute coord, everyone else's region. */
    init(localIndex: number, localCoord: number, lowRes: Int32Array): void {
        const ctx = this.context;
        ctx.setLocalIndex(localIndex);
        const level = (localCoord >>> 28) & 0x3;
        const x = (localCoord >>> 14) & 0x3fff;
        const z = localCoord & 0x3fff;
        const local = ctx.stateFor(localIndex);
        local.active = true;
        local.tileX = x;
        local.tileY = z;
        local.level = level;
        local.hasKnownPosition = true;
        for (let i = 1; i < 2048; i++) {
            if (i === localIndex) continue;
            const p = lowRes[i];
            ctx.stateFor(i).regionPacked = (((p >>> 16) & 0x3) << 28) | (((p >>> 8) & 0xff) << 14) | (p & 0xff);
        }
        this.pendingLocalSnap = true;
    }

    decode(data: Uint8Array, baseX: number, baseY: number, loopCycle: number, clientCycle: number): PlayerSyncFrame {
        const ctx = this.context;
        ctx.setBase(baseX, baseY);
        ctx.beginCycle();
        const buf = new Buf(data);
        const movements: PlayerMovementEvent[] = [];
        const spawns: PlayerSpawnEvent[] = [];
        if (this.pendingLocalSnap) {
            this.pendingLocalSnap = false;
            const s = ctx.stateFor(ctx.localIndex);
            movements.push(teleport(ctx.localIndex, s));
        }

        const players = ctx.playersIndices.slice();
        const empty = ctx.emptyIndices.slice();
        this.highResPass(buf, players, 0, movements, spawns);
        this.highResPass(buf, players, 1, movements, spawns);
        this.lowResPass(buf, empty, 1, spawns);
        this.lowResPass(buf, empty, 0, spawns);
        ctx.endUpdatePlayersCycle();

        const updateBlocks = new Map<number, PlayerUpdateBlock>();
        for (const index of ctx.pendingUpdateIndices) {
            const state = ctx.stateFor(index);
            const block = this.readBlocks(buf, state, movements, clientCycle);
            updateBlocks.set(index, block);
            this.applyPending(index, state, block, movements);
        }
        if (buf.remaining !== 0) throw new RangeError(`player info: ${buf.remaining} bytes left over`);

        return {
            baseX,
            baseY,
            localIndex: ctx.localIndex,
            loopCycle,
            clientCycle,
            movements,
            spawns,
            removals: ctx.pendingRemovalIndices.map((index) => ({ index })),
            updateBlocks,
        };
    }

    private skipCount(buf: Buf): number {
        switch (buf.gBits(2)) {
            case 0:
                return 0;
            case 1:
                return buf.gBits(5);
            case 2:
                return buf.gBits(8);
            default:
                return buf.gBits(11);
        }
    }

    private highResPass(
        buf: Buf,
        indices: number[],
        inactive: 0 | 1,
        movements: PlayerMovementEvent[],
        spawns: PlayerSpawnEvent[],
    ): void {
        const flags = this.context.flags;
        buf.startBits();
        let skip = 0;
        for (const index of indices) {
            if ((flags[index] & 1) !== inactive) continue;
            if (skip > 0) {
                skip--;
                flags[index] |= 2;
            } else if (buf.gBits(1) === 0) {
                skip = this.skipCount(buf);
                flags[index] |= 2;
            } else {
                this.highResUpdate(buf, index, movements, spawns);
            }
        }
        if (skip !== 0) throw new RangeError("player info: high resolution skip overran");
        buf.endBits();
    }

    private lowResPass(buf: Buf, indices: number[], inactive: 0 | 1, spawns: PlayerSpawnEvent[]): void {
        const flags = this.context.flags;
        buf.startBits();
        let skip = 0;
        for (const index of indices) {
            if ((flags[index] & 1) !== inactive) continue;
            if (skip > 0) {
                skip--;
                flags[index] |= 2;
            } else if (buf.gBits(1) === 0) {
                skip = this.skipCount(buf);
                flags[index] |= 2;
            } else if (this.lowResUpdate(buf, index, spawns)) {
                flags[index] |= 2;
            }
        }
        if (skip !== 0) throw new RangeError("player info: low resolution skip overran");
        buf.endBits();
    }

    private highResUpdate(buf: Buf, index: number, movements: PlayerMovementEvent[], spawns: PlayerSpawnEvent[]): void {
        const ctx = this.context;
        const extended = buf.gBits(1) === 1;
        if (extended) ctx.markForUpdate(index);
        const opcode = buf.gBits(2);
        const state = ctx.stateFor(index);
        if (opcode === 0) {
            if (extended) {
                state.pendingMove = undefined;
                return;
            }
            if (index === ctx.localIndex) throw new RangeError("player info: the local player went low resolution");
            state.regionPacked = ((state.level & 0x3) << 28) | (((state.tileX >> 13) & 0xff) << 14) | ((state.tileY >> 13) & 0xff);
            state.cachedOrientation = state.orientation & 2047;
            ctx.deactivate(index);
            if (buf.gBits(1) === 1) this.lowResUpdate(buf, index, spawns);
            return;
        }
        if (opcode === 1) {
            const dir = buf.gBits(3);
            const d = directionToDelta(dir as MovementDirection);
            this.step(index, state, state.tileX + d.dx, state.tileY + d.dy, state.level, [dir], extended, false, movements);
            return;
        }
        if (opcode === 2) {
            const d = runDirectionToDelta(buf.gBits(4))!;
            this.step(index, state, state.tileX + d.dx, state.tileY + d.dy, state.level, [], extended, false, movements);
            return;
        }
        let x: number;
        let z: number;
        let level: number;
        if (buf.gBits(1) === 0) {
            const packed = buf.gBits(12);
            let dx = (packed >> 5) & 31;
            if (dx > 15) dx -= 32;
            let dz = packed & 31;
            if (dz > 15) dz -= 32;
            x = state.tileX + dx;
            z = state.tileY + dz;
            level = (state.level + (packed >> 10)) & 0x3;
        } else {
            const packed = buf.gBits(30);
            x = (state.tileX + ((packed >> 14) & 0x3fff)) & 0x3fff;
            z = (state.tileY + (packed & 0x3fff)) & 0x3fff;
            level = (state.level + (packed >>> 28)) & 0x3;
        }
        this.step(index, state, x, z, level, [], extended, true, movements);
    }

    private step(
        index: number,
        state: PlayerSyncState,
        x: number,
        z: number,
        level: number,
        directions: number[],
        extended: boolean,
        far: boolean,
        movements: PlayerMovementEvent[],
    ): void {
        if (extended) {
            state.pendingMove = { tileX: x, tileY: z, directions, movedTwoTiles: !far && directions.length === 0, teleport: far };
            state.level = level;
            return;
        }
        state.level = level;
        const traversal = traversalOf(state.movementType);
        if (far && traversal === TELEPORT_SPEED) {
            setTile(state, x, z, false);
            movements.push(teleport(index, state));
            return;
        }
        this.move(index, state, x, z, directions, traversal, movements);
    }

    private move(
        index: number,
        state: PlayerSyncState,
        x: number,
        z: number,
        directions: number[],
        traversal: number,
        movements: PlayerMovementEvent[],
    ): void {
        const ctx = this.context;
        const lx = x - ctx.baseX;
        const lz = z - ctx.baseY;
        if (traversal === TELEPORT_SPEED || lx < 0 || lx >= SCENE_SIZE || lz < 0 || lz >= SCENE_SIZE) {
            setTile(state, x, z, false);
            movements.push(teleport(index, state));
            return;
        }
        const running = traversal === 2;
        const dx = x - state.tileX;
        const dz = z - state.tileY;
        setTile(state, x, z, running);
        movements.push({
            index,
            mode: running ? "run" : "walk",
            tile: { x, y: z, level: state.level },
            delta: directions.length === 1 ? { dx, dy: dz } : undefined,
            running,
            directions: directions.length > 0 ? directions : undefined,
            traversals: directions.length > 0 ? directions.map(() => traversal) : [traversal],
            subX: sub(x),
            subY: sub(z),
        });
    }

    private applyPending(index: number, state: PlayerSyncState, block: PlayerUpdateBlock, movements: PlayerMovementEvent[]): void {
        const pending = state.pendingMove;
        if (!pending) return;
        state.pendingMove = undefined;
        const override = typeof block.movementFlag === "number" ? block.movementFlag : -1;
        const traversal = override !== -1 ? override : traversalOf(state.movementType);
        if (pending.teleport && traversal === TELEPORT_SPEED) {
            setTile(state, pending.tileX, pending.tileY, false);
            movements.push({ ...teleport(index, state), applyAfterBlocks: true });
            return;
        }
        const before = movements.length;
        this.move(index, state, pending.tileX, pending.tileY, pending.directions, traversal, movements);
        for (let i = before; i < movements.length; i++) movements[i].applyAfterBlocks = true;
    }

    private lowResUpdate(buf: Buf, index: number, spawns: PlayerSpawnEvent[]): boolean {
        const ctx = this.context;
        const state = ctx.stateFor(index);
        const packed = state.regionPacked ?? 0;
        const level = (packed >>> 28) & 0x3;
        const rx = (packed >> 14) & 0xff;
        const rz = packed & 0xff;
        const opcode = buf.gBits(2);
        if (opcode === 0) {
            if (buf.gBits(1) === 1) this.lowResUpdate(buf, index, spawns);
            const now = state.regionPacked ?? 0;
            const x = buf.gBits(13);
            const z = buf.gBits(13);
            const extended = buf.gBits(1) === 1;
            const tileX = (((now >> 14) & 0xff) << 13) + x;
            const tileY = ((now & 0xff) << 13) + z;
            state.active = true;
            state.level = (now >>> 28) & 0x3;
            setTile(state, tileX, tileY, false);
            state.pendingMove = undefined;
            if (typeof state.cachedOrientation === "number") state.orientation = state.cachedOrientation & 2047;
            if (extended) ctx.markForUpdate(index);
            spawns.push({
                index,
                tile: { x: tileX, y: tileY, level: state.level },
                preserveQueue: false,
                needsAppearance: true,
                worldViewId: -1,
            });
            return true;
        }
        if (opcode === 1) {
            state.regionPacked = (((level + buf.gBits(2)) & 3) << 28) | (packed & 0x0fffffff);
            return false;
        }
        if (opcode === 2) {
            const bits = buf.gBits(5);
            const d = directionToDelta((bits & 7) as MovementDirection);
            state.regionPacked = (((level + (bits >> 3)) & 3) << 28) | (((rx + d.dx) & 0xff) << 14) | ((rz + d.dy) & 0xff);
            return false;
        }
        const bits = buf.gBits(18);
        state.regionPacked =
            (((level + (bits >> 16)) & 3) << 28) | (((rx + ((bits >> 8) & 0xff)) & 0xff) << 14) | ((rz + (bits & 0xff)) & 0xff);
        return false;
    }

    private readBlocks(buf: Buf, state: PlayerSyncState, movements: PlayerMovementEvent[], clientCycle: number): PlayerUpdateBlock {
        let flags = buf.g1();
        if (flags & EXTENDED_SHORT) flags += buf.g1() << 8;
        if (flags & EXTENDED_MEDIUM) flags += buf.g1() << 16;
        const block: PlayerUpdateBlock = {};
        if (flags & EXACT_MOVE) {
            const startDeltaX = buf.g1s();
            const startDeltaY = buf.g1sAlt3();
            const endDeltaX = buf.g1sAlt3();
            const endDeltaY = buf.g1sAlt3();
            const startCycle = clientCycle + buf.g2Alt1();
            const endCycle = clientCycle + buf.g2Alt2();
            const direction = buf.g2Alt3();
            const pending = state.pendingMove;
            if (pending?.teleport) {
                state.tileX = pending.tileX;
                state.tileY = pending.tileY;
                movements.push(teleport(state.index, state));
            }
            const baseX = pending ? pending.tileX : state.tileX;
            const baseY = pending ? pending.tileY : state.tileY;
            block.forcedMovement = {
                startDeltaX,
                startDeltaY,
                endDeltaX,
                endDeltaY,
                startTileX: baseX + startDeltaX,
                startTileY: baseY + startDeltaY,
                endTileX: baseX + endDeltaX,
                endTileY: baseY + endDeltaY,
                startCycle,
                endCycle,
                direction,
            };
            setTile(state, baseX + endDeltaX, baseY + endDeltaY, false);
            state.pendingMove = undefined;
        }
        if (flags & LEGACY_CHAT) {
            buf.g4();
            buf.skip(buf.g1Alt3());
        }
        let nameExtras: [string, string, string] | undefined;
        if (flags & NAME_EXTRAS) nameExtras = [buf.gjstr(), buf.gjstr(), buf.gjstr()];
        if (flags & TINTING) {
            const start = buf.g2Alt1();
            const end = buf.g2Alt3();
            const hue = buf.g1sAlt1();
            const sat = buf.g1sAlt1();
            const lum = buf.g1sAlt3();
            const amount = buf.g1Alt2();
            block.colorOverride = { startCycle: clientCycle + start, endCycle: clientCycle + end, hue, sat, lum, amount };
        }
        if (flags & FREEZE) {
            buf.g2Alt2();
            buf.g2Alt2();
            buf.g1Alt3();
        }
        if (flags & PLAYER_RESET) buf.g1Alt3();
        if (flags & MOVE_SPEED) {
            const speed = buf.g1sAlt3();
            block.movementType = speed;
            state.movementType = speed;
        }
        if (flags & SEQUENCE) {
            const id = buf.g2();
            block.animation = { seqId: id === 0xffff ? -1 : id, delay: buf.g1Alt3() };
        }
        if (flags & HITMARKS) {
            const hits: HitsplatUpdate[] = [];
            for (let n = buf.g1(); n > 0; n--) {
                const type = buf.gSmart1or2();
                const damage = buf.gSmart1or2();
                const delayCycles = buf.gSmart1or2();
                buf.gSmart1or2();
                hits.push({ type, damage, type2: -1, damage2: -1, delayCycles });
            }
            if (hits.length > 0) {
                block.hitsplats = hits;
                [block.primaryHit, block.secondaryHit, block.tertiaryHit, block.quaternaryHit] = hits;
            }
        }
        if (flags & SPOTANIM) {
            const spots: SpotAnimationUpdate[] = [];
            for (let n = buf.g1(); n > 0; n--) {
                const slot = buf.g1Alt1();
                const id = buf.g2Alt3();
                const heightAndDelay = buf.g4Alt3();
                buf.g1();
                spots.push({
                    slot,
                    id: id === 0xffff ? -1 : id,
                    height: heightAndDelay >>> 16,
                    delay: (heightAndDelay & 0xffff) + clientCycle,
                });
            }
            if (spots.length > 0) {
                block.spotAnimations = spots;
                block.spotAnimation = spots.find((s) => (s.slot ?? 0) === 0);
            }
        }
        if (flags & UNUSED_BYTE) buf.g1();
        if (flags & HEADBARS) {
            const bars: HealthBarUpdate[] = [];
            for (let n = buf.g1Alt2(); n > 0; n--) {
                const id = buf.gSmart1or2();
                const endTime = buf.gSmart1or2();
                if (endTime === 0x7fff) {
                    bars.push({ id, cycle: clientCycle, health: 0, health2: 0, cycleOffset: 0, removed: true });
                    continue;
                }
                const startTime = buf.gSmart1or2();
                const health = buf.g1Alt3();
                const health2 = endTime > 0 ? buf.g1Alt2() : health;
                bars.push({ id, cycle: clientCycle + startTime, health, health2, cycleOffset: endTime });
            }
            if (bars.length > 0) block.healthBars = bars;
        }
        if (flags & APPEARANCE) {
            const tsps = encodeTspsAppearance(new Buf(buf.gdata(buf.g1Alt2())));
            block.appearance = { payload: tsps.payload };
            if (!nameExtras) nameExtras = tsps.nameExtras;
        }
        if (flags & TRANSPARENCY) {
            buf.g2sAlt3();
            buf.g2s();
            buf.g1sAlt1();
            buf.g1sAlt3();
            buf.g1Alt1();
        }
        if (flags & CHAT) block.chat = readChat(buf);
        if (flags & SAY) block.forcedChat = buf.gjstr();
        if (flags & FACE) readFace(buf, state, block);
        if (flags & TEMP_MOVE_SPEED) block.movementFlag = buf.g1sAlt3();
        if (nameExtras) block.actions = nameExtras;
        return block;
    }
}

function traversalOf(movementType: number): number {
    if (movementType === TELEPORT_SPEED) return TELEPORT_SPEED;
    return movementType >= 0 && movementType <= 2 ? movementType : 1;
}

function setTile(state: PlayerSyncState, x: number, z: number, running: boolean): void {
    state.tileX = x;
    state.tileY = z;
    state.running = running;
    state.hasKnownPosition = true;
}

function teleport(index: number, state: PlayerSyncState): PlayerMovementEvent {
    return {
        index,
        mode: "teleport",
        tile: { x: state.tileX, y: state.tileY, level: state.level },
        subX: sub(state.tileX),
        subY: sub(state.tileY),
        snap: true,
    };
}

function readChat(buf: Buf): ChatUpdate | undefined {
    const packed = buf.g2();
    const playerType = buf.g1Alt2();
    const autoChat = buf.g1() === 1;
    const data = buf.gdataAlt3(buf.g1Alt2());
    const color = packed >>> 8;
    const patternLength = color >= 13 && color <= 20 ? color - 12 : 0;
    const extra = patternLength > 0 ? buf.gdata(patternLength) : undefined;
    return { color, effect: packed & 0xff, playerType, autoChat, text: normalizePublicChatTextOsrs(huffmanText(data)), extra };
}

export function huffmanText(data: Uint8Array): string {
    const huffman = getPlayerSyncHuffman();
    const buf = new Buf(data);
    const length = Math.min(32767, buf.gSmart1or2());
    if (!huffman) return "";
    const out = new Uint8Array(length);
    huffman.decompress(data, buf.pos, out, 0, length);
    return new TextDecoder("windows-1252").decode(out);
}

function readFace(buf: Buf, state: PlayerSyncState, block: PlayerUpdateBlock): void {
    const flag = buf.g1Alt3();
    const kind = (flag >>> 3) & 0x7;
    if (kind === 0) {
        const type = buf.gSmart1or2();
        const index = buf.gSmart2or4null();
        const fallbackAngle = buf.gSmart1or2();
        if (type === ENTITY_NPC && index >= 0) block.faceEntity = index;
        else if (type === ENTITY_PLAYER && index >= 0) block.faceEntity = index + PLAYER_TARGET_OFFSET;
        else {
            block.faceEntity = -1;
            if (fallbackAngle > 0) block.faceDir = fallbackAngle & 2047;
        }
        state.targetIndex = block.faceEntity;
    } else if (kind === 1) {
        const x = buf.gSmart1or2();
        const z = buf.gSmart1or2();
        const size = buf.gSmart1or2();
        const cx = x * 2 + (size & 0xf);
        const cz = z * 2 + ((size >>> 4) & 0xf);
        const dx = state.tileX * 2 + 1 - cx;
        const dz = state.tileY * 2 + 1 - cz;
        if (dx !== 0 || dz !== 0) block.faceDir = Math.round((Math.atan2(dx, dz) * 1024) / Math.PI) & 2047;
    } else if (kind === 2) {
        block.faceDir = buf.gSmart1or2() & 2047;
    } else {
        block.faceEntity = -1;
        state.targetIndex = -1;
    }
}
