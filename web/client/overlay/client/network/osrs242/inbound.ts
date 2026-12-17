import { deriveRegionsFromCenter, deriveRegionsFromTemplates } from "../../common/instance/InstanceTypes";
import { Buf } from "./Buf";

/** Where the 242 stream has the scene and the NPC update origin, as the packets set them. */
export type World = {
    baseX: number;
    baseY: number;
    level: number;
    npcOrigin: { x: number; z: number; level: number };
};

type InvSlot = { slot: number; itemId: number; quantity: number };
type GroundStack = { id: number; itemId: number; quantity: number; tile: { x: number; y: number; level: number }; ownership: number };

export type GpiInit = { localCoord: number; lowRes: Int32Array };

/** A 242 server packet turned into TSPS's message shapes (ServerBinaryDecoder's payloads). */
export type Translated = { messages: any[]; gpiInit?: GpiInit };

const GPI_INIT_BYTES = (18 * 2046 + 30 + 7) >> 3;
const REBUILD_HEADER_BYTES = 6;
const MAIN_INVENTORY = 93;
const STAT_COUNT = 25;
const MESSAGE_TYPES: Record<number, string> = {
    0: "game", 1: "public", 2: "public", 3: "private_in", 4: "trade", 6: "private_out", 7: "clan", 9: "channel",
    11: "game", 41: "clan", 43: "game", 44: "clan", 46: "game", 101: "trade",
};
const NO_FLAG = -1;
const RUN_VARP = 173;
const LEVELS = 4;
const BUILD_ZONES = 13;
/** UPDATE_ZONE_PARTIAL_ENCLOSED's sub-packet indices (RSProx's IndexedZoneProtDecoder), with each one's fixed size. */
const ENCLOSED = [
    "SOUND_AREA", "MAP_ANIM", "LOC_MERGE", "LOC_ANIM", "LOC_ADD_CHANGE_V3", "MAP_PROJANIM_V2", "OBJ_UNCUSTOMISE",
    "OBJ_ADD", "OBJ_COUNT", "LOC_DEL", "OBJ_CUSTOMISE", "OBJ_ENABLED_OPS", "OBJ_DEL", "SCRIPTEDPROJ_ADD",
    "SCRIPTEDPROJ_CHANGE", "LOC_ADD_CHANGE_V2",
];
const ZONE_PAYLOAD_SIZES: Record<string, number> = {
    SOUND_AREA: 7, MAP_ANIM: 6, LOC_MERGE: 14, LOC_ANIM: 4, MAP_PROJANIM_V2: 24, OBJ_UNCUSTOMISE: 7, OBJ_ADD: 14,
    OBJ_COUNT: 11, LOC_DEL: 2, OBJ_CUSTOMISE: 17, OBJ_ENABLED_OPS: 4, OBJ_DEL: 7,
};

const XP_TABLE: number[] = (() => {
    const table = [0];
    let points = 0;
    for (let level = 1; level < 127; level++) {
        points += Math.floor(level + 300 * Math.pow(2, level / 7));
        table.push(Math.floor(points / 4));
    }
    return table;
})();

function levelFor(xp: number, cap: number): number {
    let level = 1;
    while (level < cap && xp >= XP_TABLE[level]) level++;
    return level;
}

const widget = (payload: Record<string, unknown>) => ({ type: "widget", payload });

export class Inbound {
    tick = 0;
    private zone = { x: 0, z: 0, level: 0 };
    private readonly inventories = new Map<number, InvSlot[]>();
    /** Ground stacks the server has shown, for TSPS's ground_items deltas (OBJ_ADD / OBJ_COUNT / OBJ_DEL). */
    private readonly ground = new Map<number, GroundStack>();
    private groundSerial = 0;
    private nextGroundId = 1;
    /** Locs the server added, by tile, level and shape: LOC_ANIM names only the tile and shape. */
    private readonly addedLocs = new Map<string, number>();
    private readonly stats = Array.from({ length: STAT_COUNT }, () => ({ xp: 0, level: 1 }));
    private runEnergy = 10000;
    private weight = 0;
    private running = false;

    constructor(readonly world: World, private readonly localIndex: number) {}

    translate(name: string, data: Uint8Array): Translated | undefined {
        const b = new Buf(data);
        switch (name) {
            case "UPDATE_REBOOT_TIMER_V2": {
                // the update message comes first; the countdown, in game ticks, is the last two bytes
                if (b.remaining < 2) return { messages: [] };
                b.pos = data.length - 2;
                return one({ type: "system_update", payload: { remainingCentis: b.g2() * 60 } });
            }
            case "SERVER_TICK_END":
                return one({ type: "tick", payload: { tick: ++this.tick, time: Date.now() } });
            case "REBUILD_NORMAL_V2": {
                const built = this.rebuild(b);
                this.addedLocs.clear();
                return { ...built, messages: [...this.clearGround(() => true), ...built.messages] };
            }
            case "REBUILD_REGION_V2": {
                const built = this.rebuildRegion(b);
                this.addedLocs.clear();
                return { ...built, messages: [...this.clearGround(() => true), ...built.messages] };
            }

            case "UPDATE_ZONE_FULL_FOLLOWS": {
                const x = b.g1Alt3();
                const level = b.g1Alt2();
                this.zone = { x, z: b.g1Alt1(), level };
                for (const key of [...this.addedLocs.keys()]) {
                    const [lx, ly, ll] = key.split(",").map(Number);
                    if (this.inZone({ x: lx, y: ly, level: ll })) this.addedLocs.delete(key);
                }
                return { messages: this.clearGround((t) => this.inZone(t)) };
            }
            case "UPDATE_ZONE_PARTIAL_FOLLOWS": {
                const level = b.g1Alt3();
                const z = b.g1Alt2();
                this.zone = { x: b.g1Alt2(), z, level };
                return { messages: [] };
            }
            case "UPDATE_ZONE_PARTIAL_ENCLOSED": {
                const z = b.g1Alt2();
                const x = b.g1Alt2();
                this.zone = { x, z, level: b.g1Alt3() };
                const messages: any[] = [];
                while (b.remaining > 0) {
                    const name = ENCLOSED[b.g1()];
                    const message = this.zonePayload(name, b);
                    if (message === null) break;
                    if (message) messages.push(message);
                }
                return { messages };
            }
            case "OBJ_ADD":
            case "OBJ_DEL":
            case "OBJ_COUNT":
            case "LOC_ADD_CHANGE_V2":
            case "LOC_ADD_CHANGE_V3":
            case "LOC_DEL":
            case "LOC_ANIM":
            case "MAP_ANIM":
            case "SOUND_AREA":
                return { messages: [this.zonePayload(name, b)].filter(Boolean) };
            case "PROJANIM_SPECIFIC_V4": {
                const endTime = b.g2Alt2();
                const sourceIndex = b.g3sAlt1();
                const id = b.g2Alt1();
                const endHeight = b.g2();
                const targetIndex = b.g3sAlt1();
                const startTime = b.g2();
                const startHeight = b.g2Alt1();
                const end = b.g4();
                const progress = b.g2();
                const angle = b.g1Alt3();
                const start = b.g4();
                return one(projectile(id, coordTile(start), coordTile(end), sourceIndex, targetIndex, startHeight, endHeight, startTime, endTime, angle, progress));
            }
            case "MAP_ANIM_SPECIFIC": {
                const spotId = b.g2();
                const height = b.g1Alt3();
                const delay = b.g2();
                const packed = b.g3Alt1();
                const x = (((packed >> 16) & 0xff) & ~7) | ((packed >> 4) & 7);
                const z = (((packed >> 8) & 0xff) & ~7) | (packed & 7);
                const tile = { x: this.world.baseX + x, y: this.world.baseY + z, level: this.world.level };
                return one({ type: "spot", payload: { spotId, delay, height, tile } });
            }
            case "LOC_ANIM_SPECIFIC": {
                const seq = b.g2Alt2();
                const props = b.g1Alt1();
                const packed = b.g3();
                const x = (((packed >> 16) & 0xff) & ~7) | ((packed >> 4) & 7);
                const z = (((packed >> 8) & 0xff) & ~7) | (packed & 7);
                const message = this.locAnim({ x: this.world.baseX + x, y: this.world.baseY + z }, this.world.level, props, seq);
                return { messages: message ? [message] : [] };
            }
            case "MIDI_SONG_V2": {
                const fadeInDuration = b.g2Alt2();
                const fadeOutDelay = b.g2Alt3();
                const trackId = b.g2Alt2();
                const fadeOutDuration = b.g2Alt2();
                const fadeInDelay = b.g2Alt1();
                if (trackId === 0xffff) return { messages: [] };
                return one({ type: "play_song", payload: { trackId, fadeOutDelay, fadeOutDuration, fadeInDelay, fadeInDuration } });
            }
            case "MIDI_JINGLE": {
                const jingleId = b.g2();
                b.g3Alt1();
                if (jingleId === 0xffff) return { messages: [] };
                return one({ type: "play_jingle", payload: { jingleId, delay: 0 } });
            }
            case "SYNTH_SOUND": {
                const soundId = b.g2();
                const loops = b.g1();
                return one({ type: "sound", payload: { soundId, loops, delay: b.g2(), radius: 0, attenuation: 0 } });
            }
            case "HIDENPCOPS":
                return one({ type: "hide_npc_ops", payload: { hidden: b.g1() !== 0 } });
            case "HIDEOBJOPS":
                return one({ type: "hide_obj_ops", payload: { hidden: b.g1() !== 0 } });
            case "HIDELOCOPS":
                return one({ type: "hide_loc_ops", payload: { hidden: b.g1() !== 0 } });
            case "MINIMAP_TOGGLE":
                return one({ type: "minimap_state", payload: { state: b.g1() } });
            case "RESET_ANIMS":
                return one({ type: "reset_anims", payload: {} });
            case "VARP_RESET":
                return one({ type: "varp_reset", payload: {} });
            case "CAM_RESET":
                return one({ type: "camera", payload: { mode: "reset" } });
            case "CAM_SHAKE": {
                const slot = b.g1();
                const randomAmplitude = b.g1();
                const sineAmplitude = b.g1();
                return one({ type: "camera", payload: { mode: "shake", slot, randomAmplitude, sineAmplitude, sineFrequency: b.g1() } });
            }
            case "CAM_TARGET_V4": {
                const index = b.g4();
                const kind = b.g1Alt1();
                if (kind === 0) return one({ type: "camera", payload: { mode: "target", player: index, cycles: 0 } });
                if (kind === 1) return one({ type: "camera", payload: { mode: "target", npc: index, cycles: 0 } });
                if (kind === 2) return one({ type: "camera", payload: { mode: "target", worldEntity: index, cycles: 0 } });
                return one({
                    type: "camera",
                    payload: { mode: "target", x: (index >>> 14) & 0x3fff, y: index & 0x3fff, level: (index >>> 28) & 0x3, cycles: 0 },
                });
            }
            case "HINT_ARROW": {
                const kind = b.g1();
                if (kind === 1) return one({ type: "hint_arrow", payload: { arrowType: 1, a: b.g2() } });
                if (kind === 10) return one({ type: "hint_arrow", payload: { arrowType: 3, a: b.g2() } });
                if (kind === 11) {
                    const a = b.g2();
                    return one({ type: "hint_arrow", payload: { arrowType: 4, a, c: b.g3() } });
                }
                if (kind >= 2 && kind <= 6) {
                    const x = b.g2();
                    const z = b.g2();
                    const height = b.g1();
                    return one({ type: "hint_arrow", payload: { arrowType: 2, a: x, b: z, c: height, d: (kind << 2) | (this.world.level & 3) } });
                }
                return one({ type: "hint_arrow", payload: { arrowType: 0 } });
            }
            case "SET_INTERACTION_MODE": {
                const worldId = b.g2s();
                const tileMode = b.g1();
                return one({ type: "set_interaction_mode", payload: { worldId, tileMode, entityMode: b.g1() } });
            }
            case "RESET_INTERACTION_MODE":
                return one({ type: "reset_interaction_mode", payload: { worldId: b.g2s() } });
            case "SET_ACTIVE_WORLD_V2": {
                b.g2s();
                this.world.level = b.g1();
                return { messages: [] };
            }
            case "SET_NPC_UPDATE_ORIGIN": {
                const x = b.g1();
                const z = b.g1();
                this.world.npcOrigin = { x: this.world.baseX + x, z: this.world.baseY + z, level: this.world.level };
                return { messages: [] };
            }
            case "IF_OPENTOP":
                return one(widget({ action: "set_root", groupId: b.g2Alt2() }));
            case "IF_OPENSUB": {
                const targetUid = b.g4Alt2();
                const groupId = b.g2Alt2();
                return one(widget({ action: "open_sub", targetUid, groupId, type: b.g1() }));
            }
            case "IF_CLOSESUB":
                return one(widget({ action: "close_sub", targetUid: b.g4() }));
            case "IF_RESYNC_V2":
                return this.resync(b);
            case "IF_SETTEXT": {
                const uid = b.g4Alt3();
                return one(widget({ action: "set_text", uid, text: b.gjstr() }));
            }
            case "IF_SETEVENTS_V2": {
                const flags = b.g4Alt3();
                const uid = b.g4();
                const opMask = b.g4Alt1();
                const toSlot = b.g2Alt1();
                const fromSlot = b.g2Alt1();
                return one(widget({ action: "set_flags_range", uid, fromSlot, toSlot, flags, opMask }));
            }
            case "IF_SETHIDE": {
                const hidden = b.g1Alt1() === 1;
                return one(widget({ action: "set_hidden", uid: b.g4Alt3(), hidden }));
            }
            case "IF_SETPOSITION": {
                const y = b.g2sAlt1();
                const x = b.g2sAlt2();
                return one(widget({ action: "set_position", uid: b.g4Alt1(), x, y }));
            }
            case "IF_SETCOLOUR": {
                const rgb15 = b.g2() & 0x7fff;
                const colour = (((rgb15 >> 10) & 31) << 19) | (((rgb15 >> 5) & 31) << 11) | ((rgb15 & 31) << 3);
                return one(widget({ action: "set_colour", uid: b.g4Alt2(), colour }));
            }
            case "IF_SETANIM": {
                const animationId = b.g2sAlt3();
                return one(widget({ action: "set_animation", uid: b.g4Alt2(), animationId }));
            }
            case "IF_SETNPCHEAD": {
                const npcId = b.g2Alt2();
                return one(widget({ action: "set_npc_head", uid: b.g4(), npcId: npcId === 0xffff ? -1 : npcId }));
            }
            case "IF_SETPLAYERHEAD":
                return one(widget({ action: "set_player_head", uid: b.g4Alt2() }));
            case "IF_SETOBJECT": {
                const itemId = b.g2Alt2();
                const quantity = b.g4();
                return one(widget({ action: "set_item", uid: b.g4Alt1(), itemId: itemId === 0xffff ? -1 : itemId, quantity }));
            }
            case "IF_SETMODEL_V2": {
                const uid = b.g4();
                return one(widget({ action: "set_model", uid, modelId: b.g4Alt3() }));
            }
            case "IF_SETANGLE": {
                const zoom = b.g2Alt2();
                const uid = b.g4Alt2();
                const angleY = b.g2();
                const angleX = b.g2Alt1();
                return one(widget({ action: "set_angle", uid, angleX, angleY, zoom }));
            }
            case "RUNCLIENTSCRIPT":
                return one(widget({ action: "run_script", ...readScript(b) }));
            case "VARP_SMALL": {
                const value = b.g1s();
                const varpId = b.g2Alt3();
                return this.varp(varpId, value);
            }
            case "VARP_LARGE": {
                const value = b.g4Alt2();
                return this.varp(b.g2(), value);
            }
            case "MESSAGE_GAME": {
                const chatType = b.gSmart1or2();
                const from = b.g1() === 1 ? b.gjstr() : undefined;
                const text = b.gjstr();
                return one({ type: "chat", payload: { messageType: MESSAGE_TYPES[chatType] ?? "game", chatType, text, from } });
            }
            case "UPDATE_INV_FULL":
                return this.invFull(b);
            case "UPDATE_INV_PARTIAL":
                return this.invPartial(b);
            case "UPDATE_STAT_V2": {
                const xp = b.g4Alt2();
                b.g1();
                const id = b.g1Alt2();
                const currentLevel = b.g1Alt3();
                return this.stat(id, xp, currentLevel);
            }
            case "UPDATE_RUNENERGY":
                this.runEnergy = b.g2();
                return this.energy();
            case "UPDATE_RUNWEIGHT":
                this.weight = b.g2s();
                return this.energy();
            case "SET_PLAYER_OP": {
                const priority = b.g1Alt3() === 1;
                const slot = b.g1Alt2();
                const option = b.gjstr();
                return one({ type: "player_option", payload: { slot, priority, option: option === "null" ? "" : option } });
            }
            case "SET_MAP_FLAG_V2": {
                const packed = b.g4();
                if (packed === NO_FLAG) return one({ type: "destination", payload: { worldX: 0, worldY: 0 } });
                return one({ type: "destination", payload: { worldX: (packed >>> 14) & 0x3fff, worldY: packed & 0x3fff } });
            }
            case "CHAT_FILTER_SETTINGS": {
                const publicMode = b.g1();
                const tradeMode = b.g1();
                return one({ type: "chat_filter_settings", payload: { publicMode, privateMode: 0, tradeMode } });
            }
            default:
                return undefined;
        }
    }

    private rebuild(b: Buf): Translated {
        let gpiInit: GpiInit | undefined;
        if (b.remaining >= GPI_INIT_BYTES + REBUILD_HEADER_BYTES) {
            b.startBits();
            const localCoord = b.gBits(30);
            const lowRes = new Int32Array(2048);
            for (let i = 1; i < 2048; i++) if (i !== this.localIndex) lowRes[i] = b.gBits(18);
            gpiInit = { localCoord, lowRes };
            b.endBits();
        }
        const zoneZ = b.g2Alt2();
        b.g2sAlt3();
        const zoneX = b.g2Alt3();
        this.world.baseX = (zoneX - 6) * 8;
        this.world.baseY = (zoneZ - 6) * 8;
        const message = {
            type: "rebuild_normal",
            payload: {
                regionX: zoneX,
                regionY: zoneZ,
                forceReload: false,
                xteaKeys: [],
                mapRegions: deriveRegionsFromCenter(zoneX, zoneZ),
            },
        };
        return { messages: [message], gpiInit };
    }

    private rebuildRegion(b: Buf): Translated {
        const zoneZ = b.g2Alt1();
        const zoneX = b.g2Alt2();
        const forceReload = b.g1Alt2() === 1;
        b.g2();
        const templateChunks: number[][][] = [];
        b.startBits();
        for (let level = 0; level < LEVELS; level++) {
            templateChunks.push([]);
            for (let x = 0; x < BUILD_ZONES; x++) {
                templateChunks[level].push([]);
                for (let z = 0; z < BUILD_ZONES; z++) templateChunks[level][x].push(b.gBits(1) === 1 ? b.gBits(26) : -1);
            }
        }
        b.endBits();
        this.world.baseX = (zoneX - 6) * 8;
        this.world.baseY = (zoneZ - 6) * 8;
        return one({
            type: "rebuild_region",
            payload: {
                regionX: zoneX,
                regionY: zoneZ,
                forceReload,
                templateChunks,
                xteaKeys: [],
                mapRegions: deriveRegionsFromTemplates(templateChunks),
            },
        });
    }

    /** A loc or map-anim payload in the current zone; undefined if not shown yet, null if it can't be skipped. */
    private zonePayload(name: string, b: Buf): any | null | undefined {
        const tile = (packed: number) => ({
            x: this.world.baseX + this.zone.x + ((packed >> 4) & 7),
            y: this.world.baseY + this.zone.z + (packed & 7),
        });
        const level = this.zone.level;
        switch (name) {
            case "LOC_ADD_CHANGE_V2": {
                const locId = b.g2();
                const coord = b.g1Alt3();
                const props = b.g1Alt2();
                for (let n = b.g1Alt2(); n > 0; n--) {
                    b.g1();
                    b.gjstr();
                }
                const opFlags = b.g1Alt3();
                return this.locAdded({ type: "loc_add_change", payload: { locId, tile: tile(coord), level, shape: props >> 2, rotation: props & 3, opFlags } });
            }
            case "LOC_ADD_CHANGE_V3": {
                const coord = b.g1Alt2();
                const opFlags = b.g1Alt2();
                for (let n = b.g1(); n > 0; n--) {
                    b.g1();
                    b.gjstr();
                }
                const locId = b.g3Alt2();
                const props = b.g1Alt3();
                return this.locAdded({ type: "loc_add_change", payload: { locId, tile: tile(coord), level, shape: props >> 2, rotation: props & 3, opFlags } });
            }
            case "MAP_PROJANIM_V2": {
                const sourceIndex = b.g3sAlt2();
                const endTime = b.g2Alt3();
                const startHeight = b.g2Alt1();
                const endHeight = b.g2();
                const startTime = b.g2Alt1();
                const id = b.g2();
                const coord = b.g1Alt2();
                const angle = b.g1Alt1();
                const progress = b.g2Alt1();
                const end = b.g4();
                const targetIndex = b.g3sAlt1();
                const from = { ...tile(coord), level };
                return projectile(id, from, coordTile(end), sourceIndex, targetIndex, startHeight, endHeight, startTime, endTime, angle, progress);
            }
            case "MAP_ANIM": {
                const height = b.g1Alt2();
                const spotId = b.g2Alt3();
                const delay = b.g2Alt3();
                const coord = b.g1Alt2();
                return { type: "spot", payload: { spotId, delay, height, tile: { ...tile(coord), level } } };
            }
            case "SOUND_AREA": {
                const radius = b.g1Alt1();
                const coord = b.g1();
                const loops = b.g1Alt1();
                const size = b.g1Alt3();
                const delay = b.g1Alt3();
                const soundId = b.g2Alt1();
                const at = tile(coord);
                return { type: "sound", payload: { soundId, x: at.x, y: at.y, level, loops, delay, radius, attenuation: size } };
            }
            case "LOC_DEL": {
                const coord = b.g1Alt3();
                const props = b.g1Alt2();
                const at = tile(coord);
                this.addedLocs.delete(`${at.x},${at.y},${level},${props >> 2}`);
                return { type: "loc_del", payload: { tile: at, level, shape: props >> 2, rotation: props & 3 } };
            }
            case "LOC_ANIM": {
                const coord = b.g1Alt1();
                const props = b.g1Alt3();
                const seq = b.g2();
                return this.locAnim(tile(coord), level, props, seq);
            }
            case "OBJ_ADD": {
                const itemId = b.g2Alt1();
                const ownership = b.g1Alt3();
                const at = tile(b.g1Alt1());
                b.g2();
                b.g2();
                b.g1Alt1();
                b.g1();
                const quantity = b.g4Alt1();
                const stack = { id: this.nextGroundId++, itemId, quantity, tile: { ...at, level }, ownership: ownership & 3 };
                this.ground.set(stack.id, stack);
                return this.groundDelta([stack], []);
            }
            case "OBJ_DEL": {
                const itemId = b.g2Alt1();
                const at = tile(b.g1Alt3());
                const quantity = b.g4Alt1();
                const gone = this.findGround(itemId, at.x, at.y, level, quantity);
                if (!gone) return undefined;
                this.ground.delete(gone.id);
                return this.groundDelta([], [gone.id]);
            }
            case "OBJ_COUNT": {
                const at = tile(b.g1Alt2());
                const old = b.g4Alt3();
                const quantity = b.g4();
                const itemId = b.g2Alt3();
                const stack = this.findGround(itemId, at.x, at.y, level, old);
                if (!stack) return undefined;
                stack.quantity = quantity;
                return this.groundDelta([stack], []);
            }
            default: {
                const size = ZONE_PAYLOAD_SIZES[name];
                if (size === undefined) return null;
                b.skip(size);
                return undefined;
            }
        }
    }

    private locAdded(message: any): any {
        const { locId, tile, level, shape } = message.payload;
        this.addedLocs.set(`${tile.x},${tile.y},${level},${shape}`, locId);
        return message;
    }

    /** TSPS animates a loc by its id; the packet gives the tile and shape, so the id comes from the loc there. */
    private locAnim(tile: { x: number; y: number }, level: number, props: number, seq: number): any {
        const shape = props >> 2;
        const locId = this.addedLocs.get(`${tile.x},${tile.y},${level},${shape}`) ?? sceneLocId(tile, level, shape);
        if (locId === undefined) return undefined;
        return { type: "loc_anim", payload: { locId, tile, level, shape, rotation: props & 3, animId: seq === 0xffff ? -1 : seq } };
    }

    private resync(b: Buf): Translated {
        const messages: any[] = [widget({ action: "set_root", groupId: b.g2() })];
        for (let n = b.g2(); n > 0; n--) {
            const targetUid = b.g4();
            const groupId = b.g2();
            messages.push(widget({ action: "open_sub", targetUid, groupId, type: b.g1() }));
        }
        while (b.remaining > 0) {
            const uid = b.g4();
            const fromSlot = b.g2();
            const toSlot = b.g2();
            const flags = b.g4();
            const opMask = b.g4();
            messages.push(widget({ action: "set_flags_range", uid, fromSlot, toSlot, flags, opMask }));
        }
        return { messages };
    }

    private varp(varpId: number, value: number): Translated {
        const messages: any[] = [{ type: "varp", payload: { varpId, value } }];
        if (varpId === RUN_VARP) {
            this.running = value === 1;
            messages.push(...this.energy().messages);
        }
        return { messages };
    }

    private invFull(b: Buf): Translated {
        b.g4();
        const inventory = b.g2();
        const capacity = b.g2();
        const slots: InvSlot[] = [];
        for (let slot = 0; slot < capacity; slot++) {
            let quantity = b.g1Alt1();
            if (quantity >= 0xff) quantity = b.g4Alt3();
            slots.push({ slot, itemId: b.g2Alt3() - 1, quantity });
        }
        this.inventories.set(inventory, slots);
        if (inventory === MAIN_INVENTORY) return one({ type: "inventory", payload: { kind: "snapshot", slots } });
        return this.inventorySnapshot(inventory);
    }

    private groundDelta(upserts: GroundStack[], removes: number[]): any {
        return { type: "ground_items", payload: { kind: "delta", serial: ++this.groundSerial, upserts: upserts.map((g) => ({ ...g, tile: { ...g.tile } })), removes } };
    }

    /** A stack on a tile, the one with [quantity] first (two of one obj can lie on a tile). */
    private findGround(itemId: number, x: number, y: number, level: number, quantity: number): GroundStack | undefined {
        let any: GroundStack | undefined;
        for (const g of this.ground.values()) {
            if (g.itemId !== itemId || g.tile.x !== x || g.tile.y !== y || g.tile.level !== level) continue;
            if (g.quantity === quantity) return g;
            any ??= g;
        }
        return any;
    }

    private inZone(t: { x: number; y: number; level: number }): boolean {
        const x = this.world.baseX + this.zone.x;
        const y = this.world.baseY + this.zone.z;
        return t.level === this.zone.level && t.x >= x && t.x < x + 8 && t.y >= y && t.y < y + 8;
    }

    /** Drops the ground stacks [which] picks (a zone sent afresh, or a new scene). */
    private clearGround(which: (t: { x: number; y: number; level: number }) => boolean): any[] {
        const removes: number[] = [];
        for (const g of this.ground.values()) if (which(g.tile)) removes.push(g.id);
        if (removes.length === 0) return [];
        for (const id of removes) this.ground.delete(id);
        return [this.groundDelta([], removes)];
    }

    /** The obj in a slot of an inventory as the server last sent it (-1: empty or unknown). */
    objAt(inventory: number, slot: number): number {
        return this.inventories.get(inventory)?.[slot]?.itemId ?? -1;
    }

    private invPartial(b: Buf): Translated {
        b.g4();
        const inventory = b.g2();
        const slots = this.inventories.get(inventory) ?? [];
        this.inventories.set(inventory, slots);
        const messages: any[] = [];
        while (b.remaining > 0) {
            const slot = b.gSmart1or2();
            const id = b.g2();
            let quantity = 0;
            if (id !== 0) {
                quantity = b.g1();
                if (quantity >= 0xff) quantity = b.g4();
            }
            const entry = { slot, itemId: id - 1, quantity };
            for (let i = slots.length; i <= slot; i++) slots.push({ slot: i, itemId: -1, quantity: 0 });
            slots[slot] = entry;
            if (inventory === MAIN_INVENTORY) messages.push({ type: "inventory", payload: { kind: "slot", slot: entry } });
        }
        if (inventory === MAIN_INVENTORY) return { messages };
        return this.inventorySnapshot(inventory);
    }

    /** Any inventory but the main one reaches TSPS's CS2 inventories the way its run_script carries them. */
    private inventorySnapshot(inventory: number): Translated {
        const slots = this.inventories.get(inventory) ?? [];
        return one(widget({ action: "run_script", scriptId: -1, args: [], inventories: { [inventory]: { capacity: slots.length, slots } } }));
    }

    private stat(id: number, xp: number, currentLevel: number): Translated {
        if (id >= STAT_COUNT) return { messages: [] };
        const baseLevel = levelFor(xp, 99);
        this.stats[id] = { xp, level: baseLevel };
        const totalLevel = this.stats.reduce((sum, s) => sum + s.level, 0);
        const skill = {
            id,
            xp,
            baseLevel,
            virtualLevel: levelFor(xp, 126),
            boost: currentLevel - baseLevel,
            currentLevel,
        };
        return one({ type: "skills", payload: { kind: "delta", skills: [skill], totalLevel, combatLevel: this.combatLevel() } });
    }

    /** The standard combat level formula over attack, defence, strength, hitpoints, ranged, prayer, magic. */
    private combatLevel(): number {
        const [att, def, str, hp, rng, pray, mage] = this.stats.map((s) => s.level);
        const base = (def + hp + Math.floor(pray / 2)) / 4;
        const melee = (13 / 40) * (att + str);
        const range = (13 / 40) * Math.floor(rng * 1.5);
        const magic = (13 / 40) * Math.floor(mage * 1.5);
        return Math.floor(base + Math.max(melee, range, magic));
    }

    private energy(): Translated {
        return one({
            type: "run_energy",
            payload: {
                percent: Math.floor(this.runEnergy / 100),
                running: this.running,
                units: this.runEnergy,
                weight: this.weight,
            },
        });
    }
}

function coordTile(packed: number): { x: number; y: number; level: number } {
    return { x: (packed >>> 14) & 0x3fff, y: packed & 0x3fff, level: (packed >>> 28) & 0x3 };
}

/** A pathing entity in a 242 projectile: player index + 1 negated, NPC index + 1, or 0 for none. */
function actorRef(index: number): { kind: "player" | "npc"; serverId: number } | undefined {
    if (index < 0) return { kind: "player", serverId: -index - 1 };
    if (index > 0) return { kind: "npc", serverId: index - 1 };
    return undefined;
}

function projectile(
    projectileId: number,
    from: { x: number; y: number; level: number },
    to: { x: number; y: number; level: number },
    sourceIndex: number,
    targetIndex: number,
    sourceHeight: number,
    endHeight: number,
    startCycleOffset: number,
    endCycleOffset: number,
    slope: number,
    startPos: number,
): any {
    return {
        type: "projectiles",
        payload: {
            list: [{
                projectileId,
                source: { tileX: from.x, tileY: from.y, plane: from.level, actor: actorRef(sourceIndex) },
                target: { tileX: to.x, tileY: to.y, plane: to.level, actor: actorRef(targetIndex) },
                sourceHeight,
                endHeight,
                slope,
                startPos,
                startCycleOffset,
                endCycleOffset,
            }],
        },
    };
}

function one(message: any): Translated {
    return { messages: [message] };
}

/** RUNCLIENTSCRIPT: the type string, then the arguments last to first, then the script id. */
function readScript(b: Buf): { scriptId: number; args: Array<number | string> } {
    const types = b.gjstr();
    const args: Array<number | string> = [];
    for (let i = types.length - 1; i >= 0; i--) {
        const t = types[i];
        if (t === "s") args.unshift(b.gjstr());
        else if (t === "Ï") args.unshift(Number(b.g8()));
        else if (t === "W" || t === "X") throw new Error(`clientscript array argument ${t} is not supported yet`);
        else args.unshift(b.g4());
    }
    return { scriptId: b.g4(), args };
}

function sceneLocId(tile: { x: number; y: number }, level: number, shape: number): number | undefined {
    const renderer = (globalThis as any).__osrsClient?.renderer;
    const locs: { id: number; level: number; typeRot?: number }[] = renderer?.getLocIdsAtTileAllLevels?.(tile.x, tile.y) ?? [];
    const shaped = locs.filter((l) => l.typeRot === undefined || (l.typeRot & 0x3f) === shape);
    return (shaped.find((l) => l.level === level) ?? shaped[0])?.id;
}
