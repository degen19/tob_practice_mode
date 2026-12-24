import { ClientState } from "../../game/ClientState";
import { emitPlayerSync } from "../serverConnection/domain/skills";
import { processServerMessage } from "../serverConnection/handlers/dispatch";
import { state } from "../serverConnection/state";
import { getClientCycle } from "../serverConnection/timing";
import type { GameSocket } from "../serverConnection/connection/GameSocket";
import { WIRE_PROTOCOL_CHANNEL, WIRE_PROTOCOL_VERSION } from "../serverConnection/protocolCompatibility";
import { Inbound, type World } from "./inbound";
import { startLoginForm } from "./LoginForm";
import { MobileExtras } from "./MobileExtras";
import { MOBILE_ORBS, MobileFrame } from "./MobileFrame";
import { prefersMobileGameframe } from "../../common/utils/DeviceUtil";
import { NpcInfo242 } from "./NpcInfo242";
import { PlayerInfo242 } from "./PlayerInfo242";
import { PROT, clientCheat, messagePublic, opNpc, opPlayer, opLoc, opObj, ifButtonD, ifButtonT, opLocT, opNpcT, opObjT, opPlayerT, translateTspsPackets, type Held } from "./outbound";
import { Out } from "./Buf";
import { GameSocket as RelaySocket } from "./lib/net/socket.js";
import { GameStream } from "./lib/net/game.js";
import { Js5 } from "./lib/net/js5.js";
import { login } from "./lib/net/login.js";
import { decompress } from "./lib/cache/container.js";
import { parseMasterIndex } from "./lib/cache/index.js";

const REVISION = 242;
const CONNECTING = 0;
const OPEN = 1;
const CLOSING = 2;
const CLOSED = 3;
const TICK_MS = 600;
const RESIZABLE = 2;
const LOGOUT_BUTTON = (182 << 16) | 8;
const NO_SLOT = 0xffff;
const INVENTORY_ITEMS = (149 << 16) | 0;
const MAIN_INVENTORY = 93;
/** The inventory's if_button op for each of an obj's five inventory ops (the server's HeldOpScript: op2-4, 6, 7). */
const HELD_OPS = [2, 3, 4, 6, 7];
const EXAMINE_OP = 10;
const TAKE_OP = 3;

/** The server's RSA modulus, from server.json's game.modulus (REACT_APP_GAME_MODULUS in development). */
export function gameModulus(): string {
    const fromWindow = (globalThis as any).__TOB_GAME_MODULUS__;
    return String(fromWindow ?? process.env.REACT_APP_GAME_MODULUS ?? "");
}

startLoginForm();

/**
 * TSPS's game socket, speaking revision 242 to the game server through the WebSocket relay.
 * TSPS hands it its message objects (send.ts) and its encoded packets (PacketWriter); the
 * server's packets come back as the message shapes TSPS's handlers already take, so its scene,
 * widgets and plugins run unchanged.
 */
export class Osrs242Session extends EventTarget implements GameSocket {
    binaryType: BinaryType = "arraybuffer";
    readonly bufferedAmount = 0;
    readyState = CONNECTING;
    private socket: any;
    private stream: any;
    private username = "";
    private index = -1;
    private member = true;
    private staffModLevel = 0;
    private handshaken = false;
    private held: any[] = [];
    private readonly world: World = { baseX: 0, baseY: 0, level: 0, npcOrigin: { x: 0, z: 0, level: 0 } };
    private inbound?: Inbound;
    private playerInfo?: PlayerInfo242;
    private npcInfo?: NpcInfo242;
    private readonly frame = new MobileFrame(prefersMobileGameframe());
    private readonly mobileExtras = new MobileExtras((message) => this.deliver(message));
    readonly stats = { packets: 0, unknown: new Map<string, number>(), errors: 0, chat: [] as string[], sent: [] as string[] };

    constructor(readonly url: string) {
        super();
        (globalThis as any).__osrs242 = this;
        RelaySocket.open(url).then(
            (socket: any) => {
                if (this.readyState !== CONNECTING) return socket.close();
                this.socket = socket;
                socket.ws.addEventListener("close", () => this.closed(1006, "connection lost", false));
                this.readyState = OPEN;
                this.dispatchEvent(new Event("open"));
            },
            () => this.closed(1006, `cannot reach ${url}`, false),
        );
    }

    send(data: ArrayBuffer | ArrayBufferView): void {
        if (!this.stream) return;
        const bytes = data instanceof ArrayBuffer ? new Uint8Array(data) : new Uint8Array(data.buffer, data.byteOffset, data.byteLength);
        translateTspsPackets(bytes, this.sendPacket, (opcode) => this.unknown(`tsps packet ${opcode}`), (uid) => this.frame.toServer(uid));
    }

    /** TSPS's own message objects (send.ts), answered here or sent as their 242 packets. */
    sendMessage(msg: { type: string; payload?: any }): void {
        const p = msg.payload ?? {};
        switch (msg.type) {
            case "hello":
                this.deliver({ type: "plugin_message", payload: { channel: WIRE_PROTOCOL_CHANNEL, data: { version: WIRE_PROTOCOL_VERSION } } });
                this.deliver({ type: "welcome", payload: { tickMs: TICK_MS, serverTime: Date.now() } });
                return;
            case "login":
                void this.login(String(p.username ?? ""), String(p.password ?? ""));
                return;
            case "handshake":
                this.handshake();
                return;
            case "chat":
                this.chat(String(p.text ?? ""), p.colorId | 0, p.effectId | 0, p.pattern);
                return;
            case "logout":
                this.sendPacket(PROT.IF_BUTTONX, new Out().p4(LOGOUT_BUTTON).p2(NO_SLOT).p2(NO_SLOT).p1(1).toBytes());
                return;
            case "interact":
                this.sendPacket(PROT.OPPLAYER[p.mode === "trade" ? 3 : 2], opPlayer(p.mode === "trade" ? 4 : 3, p.targetId | 0, 0));
                return;
            case "loc_interact": {
                const op = Math.max(1, Math.min(5, p.opNum | 0 || 1));
                this.sendPacket(PROT.OPLOC[op - 1], opLoc(op, p.id | 0, p.tile.x | 0, p.tile.y | 0, 0, Math.max(0, (p.subOpId | 0) - 1)));
                return;
            }
            case "walk":
                this.sendPacket(PROT.MOVE_GAMECLICK, new Out().p1Alt2(p.run ? 1 : 0).p2(p.to.x | 0).p2Alt2(p.to.y | 0).toBytes());
                return;
            case "resume_countdialog":
                this.sendPacket(PROT.RESUME_P_COUNTDIALOG, new Out().p4(p.amount | 0).toBytes());
                return;
            case "resume_namedialog":
                this.sendPacket(PROT.RESUME_P_NAMEDIALOG, new Out().pjstr(String(p.value ?? "")).toBytes());
                return;
            case "resume_stringdialog":
                this.sendPacket(PROT.RESUME_P_STRINGDIALOG, new Out().pjstr(String(p.value ?? "")).toBytes());
                return;
            case "inventory_use": {
                const op = this.heldOp(p.itemId | 0, String(p.option ?? ""));
                if (op === undefined) return this.unknown(`inventory_use ${p.option}`);
                this.sendPacket(PROT.IF_BUTTONX, new Out().p4(INVENTORY_ITEMS).p2(p.slot | 0).p2(p.itemId | 0).p1(op).toBytes());
                return;
            }
            case "inventory_move": {
                const from = this.invSlot(p.from | 0);
                const to = this.invSlot(p.to | 0);
                this.sendPacket(PROT.IF_BUTTOND, ifButtonD(from, to));
                return;
            }
            case "inventory_use_on": {
                const held = this.invSlot(p.slot | 0, p.itemId | 0);
                const t = p.target ?? {};
                const x = t.tile?.x | 0;
                const z = t.tile?.y | 0;
                switch (t.kind) {
                    case "inv":
                        this.sendPacket(PROT.IF_BUTTONT, ifButtonT(held, this.invSlot(t.slot | 0, t.itemId | 0)));
                        return;
                    case "npc":
                        this.sendPacket(PROT.OPNPCT, opNpcT(t.id | 0, 0, held));
                        return;
                    case "player":
                        this.sendPacket(PROT.OPPLAYERT, opPlayerT(t.id | 0, 0, held));
                        return;
                    case "loc":
                        this.sendPacket(PROT.OPLOCT, opLocT(t.id | 0, x, z, 0, held));
                        return;
                    case "obj":
                        this.sendPacket(PROT.OPOBJT, opObjT(t.id | 0, x, z, 0, held));
                        return;
                }
                return this.unknown(`inventory_use_on ${t.kind}`);
            }
            case "ground_item_action": {
                const op = Math.max(1, Math.min(5, (p.opNum | 0) || TAKE_OP));
                this.sendPacket(PROT.OPOBJ[op - 1], opObj(op, p.itemId | 0, p.tile?.x | 0, p.tile?.y | 0, 0, 0));
                return;
            }
            case "ping":
            case "varp_transmit":
            case "interact_stop":
            case "debug":
                return;
            case "plugin_message": {
                if (p?.channel !== "gameframe:layout") return;
                const groupId = this.frame.setActive(p.data?.mobile === true);
                if (groupId !== undefined) this.deliver({ type: "widget", payload: { action: "set_root", groupId } });
                return;
            }
            default:
                this.unknown(`message ${msg.type}`);
        }
    }

    /** An inventory slot as the game knows it: the inventory's items component, the slot and the obj in it. */
    private invSlot(slot: number, obj?: number): Held {
        const known = obj ?? this.inbound?.objAt(MAIN_INVENTORY, slot) ?? -1;
        return { widget: INVENTORY_ITEMS, slot, obj: known >= 0 ? known : NO_SLOT };
    }

    /** The if_button op for an inventory option by its name: the obj's own ops, as the real client numbers them. */
    private heldOp(itemId: number, option: string): number | undefined {
        const wanted = option.trim().toLowerCase();
        if (wanted === "examine") return EXAMINE_OP;
        const type = (globalThis as any).__osrsClient?.objTypeLoader?.load?.(itemId);
        const ops: (string | null)[] = type?.inventoryActions ?? [];
        const index = ops.findIndex((o) => (o ?? "").toLowerCase() === wanted);
        if (index >= 0) return HELD_OPS[index];
        return wanted === "drop" ? HELD_OPS[4] : undefined;
    }

    close(code = 1000, reason = ""): void {
        if (this.readyState >= CLOSING) return;
        this.readyState = CLOSING;
        try {
            this.stream ? this.stream.close() : this.socket?.close();
        } catch {}
        this.closed(code, reason, true);
    }

    /** Called from OsrsClient.applyNpcInfo's patch: NPC_INFO already decoded into TSPS's frame. */
    private emitNpcInfo(frame: any, large: boolean): void {
        for (const cb of state.npcInfoListeners) {
            try {
                cb({ loopCycle: this.inbound?.tick ?? 0, large, crossFloor: false, rootTileX: this.world.npcOrigin.x, rootTileY: this.world.npcOrigin.z, packet: new Uint8Array(1), frame } as any);
            } catch (err) {
                console.warn("[osrs242] npc_info listener error", err);
            }
        }
    }

    private readonly sendPacket = (prot: readonly [number, number], payload: Uint8Array): void => {
        this.stats.sent.push(`${prot[0]}:${Array.from(payload, (b) => b.toString(16).padStart(2, "0")).join("")}`);
        if (this.stats.sent.length > 50) this.stats.sent.shift();
        this.stream?.send(prot[0], payload, prot[1]);
    };

    private async login(username: string, password: string): Promise<void> {
        this.username = username;
        try {
            const crcs = await this.archiveCrcs();
            const session = await login(this.socket, { revision: REVISION, modulus: gameModulus(), username, password, crcs, onProof: undefined });
            this.index = session.index;
            this.member = session.member;
            this.staffModLevel = session.staffModLevel;
            this.stream = new GameStream(this.socket, session.inCipher, session.outCipher);
            this.inbound = new Inbound(this.world, this.index);
            this.playerInfo = new PlayerInfo242();
            this.npcInfo = new NpcInfo242((typeId) => npcTypeSizes(typeId));
            this.sendPacket(PROT.WINDOW_STATUS, new Out().p1(RESIZABLE).p2(window.innerWidth).p2(window.innerHeight).toBytes());
            this.deliver({ type: "login_response", payload: { success: true, displayName: username } });
            void this.readLoop();
        } catch (err) {
            const error = (err as Error)?.message ?? String(err);
            this.deliver({ type: "login_response", payload: { success: false, error } });
            // TSPS wipes the reason off the login screen on any other close before a first login
            this.close(1000, "logout");
        }
    }

    private async archiveCrcs(): Promise<number[]> {
        const js5Socket = await RelaySocket.open(this.url);
        try {
            const js5 = await Js5.connect(js5Socket, REVISION);
            const master = await decompress(await js5.request(255, 255));
            return parseMasterIndex(master).map((a: any) => a.crc | 0);
        } finally {
            js5Socket.close();
        }
    }

    private handshake(): void {
        if (this.handshaken || this.index < 0) return;
        this.handshaken = true;
        processServerMessage({
            type: "handshake",
            payload: { id: this.index, name: this.username, chatIcons: [], isAdmin: this.staffModLevel > 0, membersWorld: this.member },
        });
        const held = this.held;
        this.held = [];
        for (const packet of held) this.handle(packet);
    }

    private chat(text: string, colour: number, effect: number, pattern?: number[]): void {
        if (text.startsWith("::")) {
            this.sendPacket(PROT.CLIENT_CHEAT, clientCheat(text.slice(2)));
            return;
        }
        const payload = messagePublic(text, colour, effect, pattern);
        if (payload) this.sendPacket(PROT.MESSAGE_PUBLIC, payload);
    }

    private async readLoop(): Promise<void> {
        try {
            while (this.readyState === OPEN) {
                const packet = await this.stream.next();
                this.stats.packets++;
                if (this.handshaken) this.handle(packet);
                else this.held.push(packet);
            }
        } catch (err) {
            if (this.readyState === OPEN) {
                console.error("[osrs242] game stream ended", err);
                this.closed(1006, (err as Error)?.message ?? "stream error", false);
            }
        }
    }

    private handle(packet: { name: string; payload: { data: Uint8Array } }): void {
        const data = packet.payload.data;
        try {
            switch (packet.name) {
                case "PLAYER_INFO":
                    this.playerSync(data);
                    return;
                case "NPC_INFO_SMALL_V6":
                case "NPC_INFO_LARGE_V6": {
                    const large = packet.name === "NPC_INFO_LARGE_V6";
                    const frame = this.npcInfo!.decode(data, large, this.world.npcOrigin, getClientCycle());
                    this.emitNpcInfo(frame, large);
                    return;
                }
                case "LOGOUT":
                case "LOGOUT_WITHREASON":
                    this.deliver({ type: "logout_response", payload: { success: true } });
                    this.close(1000, "logout");
                    return;
            }
            const translated = this.inbound!.translate(packet.name, data);
            if (!translated) {
                this.unknown(packet.name);
                return;
            }
            if (translated.gpiInit) this.playerInfo!.init(this.index, translated.gpiInit.localCoord, translated.gpiInit.lowRes);
            for (const message of translated.messages) {
                if (message.type !== "widget") {
                    this.deliver(message);
                    continue;
                }
                const payload = this.frame.inbound(message.payload);
                this.deliver({ ...message, payload });
                if (payload.action === "open_sub" && payload.groupId === MOBILE_ORBS) this.mobileExtras.orbsOpened();
            }
            if (packet.name === "SERVER_TICK_END") this.mobileExtras.tick();
        } catch (err) {
            this.stats.errors++;
            console.error(`[osrs242] ${packet.name} (${data.length} bytes)`, err);
        }
    }

    private playerSync(data: Uint8Array): void {
        const info = this.playerInfo!;
        const frame = info.decode(data, this.world.baseX, this.world.baseY, this.inbound!.tick, getClientCycle());
        state.playerSyncContext = info.context;
        ClientState.baseX = this.world.baseX;
        ClientState.baseY = this.world.baseY;
        emitPlayerSync(frame);
    }

    private deliver(message: any): void {
        if (message.type === "chat") {
            this.stats.chat.push(message.payload.text);
            if (this.stats.chat.length > 50) this.stats.chat.shift();
        }
        try {
            processServerMessage(message);
        } catch (err) {
            this.stats.errors++;
            console.error(`[osrs242] handling ${message?.type}`, err);
        }
    }

    private unknown(what: string): void {
        const n = this.stats.unknown.get(what) ?? 0;
        this.stats.unknown.set(what, n + 1);
        if (n === 0) console.debug(`[osrs242] not translated yet: ${what}`);
    }

    private closed(code: number, reason: string, wasClean: boolean): void {
        if (this.readyState === CLOSED) return;
        this.readyState = CLOSED;
        try {
            this.stream?.close();
        } catch {}
        const event = new Event("close") as any;
        event.code = code;
        event.reason = reason;
        event.wasClean = wasClean;
        this.dispatchEvent(event);
    }
}

function npcTypeSizes(typeId: number): { recolours: number; retextures: number } {
    const type = (globalThis as any).__osrsClient?.npcTypeLoader?.load?.(typeId);
    return { recolours: type?.recolorFrom?.length ?? 0, retextures: type?.retextureFrom?.length ?? 0 };
}
