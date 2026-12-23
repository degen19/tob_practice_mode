import { ClientPacketId, getPacketLength } from "../../common/network/ClientPacketId";
import { getPlayerSyncHuffman } from "../../game/sync/HuffmanProvider";
import { Buf, Out } from "./Buf";

/** Revision 242 client packets: opcode and size (-1 byte-sized, -2 short-sized), from rsprot's GameClientProt. */
export const PROT = {
    IF_BUTTON: [81, 4],
    IF_BUTTONX: [71, 9],
    IF_SUBOP: [94, 10],
    MOVE_GAMECLICK: [55, -1],
    OPPLAYER: [[22, 3], [8, 3], [72, 3], [53, 3], [69, 3], [73, 3], [95, 3], [104, 3]],
    OPNPC: [[52, 4], [93, 4], [10, 4], [34, 4], [44, 4]],
    OPNPC6: [88, 2],
    OPLOC: [[50, 8], [87, 8], [97, 8], [64, 8], [68, 8]],
    OPLOC6: [12, 2],
    OPOBJ: [[98, 8], [3, 8], [76, 8], [32, 8], [101, 8]],
    CLIENT_CHEAT: [23, -1],
    MESSAGE_PUBLIC: [9, -1],
    RESUME_PAUSEBUTTON: [99, 6],
    RESUME_P_COUNTDIALOG: [31, 4],
    RESUME_P_NAMEDIALOG: [33, -1],
    RESUME_P_STRINGDIALOG: [39, -1],
    CLOSE_MODAL: [103, 0],
    IF_BUTTOND: [19, 16],
    IF_BUTTONT: [30, 16],
    OPNPCT: [20, 11],
    OPLOCT: [25, 16],
    OPOBJT: [91, 15],
    OPPLAYERT: [106, 11],
    MAP_BUILD_COMPLETE: [35, 0],
    WINDOW_STATUS: [79, 5],
} as const;

export type Send = (prot: readonly [number, number], payload: Uint8Array) => void;

type Fields = Record<string, number>;
type Spec = Array<[string, keyof Buf]>;

/** TSPS's own packet layouts (its MenuAction / outgoing senders), read back with the matching Buf reader. */
const TSPS_LAYOUTS: Partial<Record<ClientPacketId, Spec>> = {
    [ClientPacketId.MOVE_GAMECLICK]: [["z", "g2Alt2"], ["ctrl", "g1Alt2"], ["x", "g2Alt2"], ["obj", "g2Alt3"]],
    [ClientPacketId.OPPLAYER1]: [["ctrl", "g1Alt3"], ["index", "g2"]],
    [ClientPacketId.OPPLAYER2]: [["ctrl", "g1"], ["index", "g2"]],
    [ClientPacketId.OPPLAYER3]: [["ctrl", "g1Alt3"], ["index", "g2"]],
    [ClientPacketId.OPPLAYER4]: [["index", "g2"], ["ctrl", "g1Alt2"]],
    [ClientPacketId.OPPLAYER5]: [["index", "g2Alt2"], ["ctrl", "g1Alt3"]],
    [ClientPacketId.OPPLAYER6]: [["index", "g2"], ["ctrl", "g1Alt2"]],
    [ClientPacketId.OPPLAYER7]: [["index", "g2Alt3"], ["ctrl", "g1Alt3"]],
    [ClientPacketId.OPPLAYER8]: [["ctrl", "g1"], ["index", "g2Alt3"]],
    [ClientPacketId.OPNPC1_ALT]: [["ctrl", "g1"], ["index", "g2Alt2"]],
    [ClientPacketId.OPNPC2]: [["index", "g2Alt2"], ["ctrl", "g1"]],
    [ClientPacketId.OPNPC3]: [["index", "g2Alt3"], ["ctrl", "g1Alt2"]],
    [ClientPacketId.OPNPC4]: [["ctrl", "g1Alt2"], ["index", "g2Alt1"]],
    [ClientPacketId.OPNPC1]: [["ctrl", "g1Alt1"], ["index", "g2Alt1"]],
    [ClientPacketId.EXAMINE_NPC]: [["id", "g2Alt3"]],
    [ClientPacketId.OPLOC1]: [["x", "g2Alt3"], ["z", "g2Alt1"], ["ctrl", "g1Alt2"], ["id", "g2Alt2"]],
    [ClientPacketId.OPLOC2]: [["x", "g2Alt2"], ["z", "g2Alt2"], ["ctrl", "g1Alt3"], ["id", "g2"]],
    [ClientPacketId.OPLOC3]: [["z", "g2Alt1"], ["id", "g2Alt1"], ["x", "g2Alt2"], ["ctrl", "g1Alt3"]],
    [ClientPacketId.OPLOC4]: [["x", "g2Alt3"], ["id", "g2Alt1"], ["z", "g2Alt3"], ["ctrl", "g1Alt2"]],
    [ClientPacketId.OPLOC5]: [["x", "g2"], ["ctrl", "g1Alt1"], ["z", "g2Alt3"], ["id", "g2Alt3"]],
    [ClientPacketId.EXAMINE_LOC]: [["id", "g2Alt2"]],
    [ClientPacketId.OPOBJ1]: [["ctrl", "g1Alt3"], ["z", "g2Alt1"], ["id", "g2Alt3"], ["x", "g2Alt3"]],
    [ClientPacketId.OPOBJ2]: [["x", "g2Alt3"], ["z", "g2Alt1"], ["id", "g2"], ["ctrl", "g1"]],
    [ClientPacketId.OPOBJ3]: [["id", "g2Alt1"], ["x", "g2Alt3"], ["z", "g2Alt2"], ["ctrl", "g1Alt3"]],
    [ClientPacketId.OPOBJ4]: [["id", "g2Alt2"], ["z", "g2Alt2"], ["ctrl", "g1Alt2"], ["x", "g2Alt3"]],
    [ClientPacketId.OPOBJ5]: [["id", "g2Alt3"], ["x", "g2Alt1"], ["z", "g2Alt1"], ["ctrl", "g1Alt3"]],
    [ClientPacketId.IF_BUTTON]: [["widget", "g4"]],
    [ClientPacketId.IF_BUTTONX]: [["widget", "g4"], ["slot", "g2"], ["obj", "g2"], ["op", "g1"]],
    [ClientPacketId.IF_BUTTON_SUB]: [["widget", "g4"], ["slot", "g2"], ["obj", "g2"], ["op", "g1"], ["subop", "g1"]],
    [ClientPacketId.RESUME_PAUSEBUTTON]: [["sub", "g2Alt2"], ["widget", "g4"]],
};

const IF_BUTTON_OPS: Partial<Record<ClientPacketId, number>> = {
    [ClientPacketId.IF_BUTTON1]: 1,
    [ClientPacketId.IF_BUTTON2]: 2,
    [ClientPacketId.IF_BUTTON3]: 3,
    [ClientPacketId.IF_BUTTON4]: 4,
    [ClientPacketId.IF_BUTTON5]: 5,
    [ClientPacketId.IF_BUTTON6]: 6,
    [ClientPacketId.IF_BUTTON7]: 7,
    [ClientPacketId.IF_BUTTON8]: 8,
    [ClientPacketId.IF_BUTTON9]: 9,
    [ClientPacketId.IF_BUTTON10]: 10,
};
const OPPLAYERS = [
    ClientPacketId.OPPLAYER1, ClientPacketId.OPPLAYER2, ClientPacketId.OPPLAYER3, ClientPacketId.OPPLAYER4,
    ClientPacketId.OPPLAYER5, ClientPacketId.OPPLAYER6, ClientPacketId.OPPLAYER7, ClientPacketId.OPPLAYER8,
];
const OPNPCS = [ClientPacketId.OPNPC1_ALT, ClientPacketId.OPNPC2, ClientPacketId.OPNPC3, ClientPacketId.OPNPC4, ClientPacketId.OPNPC1];
const OPLOCS = [ClientPacketId.OPLOC1, ClientPacketId.OPLOC2, ClientPacketId.OPLOC3, ClientPacketId.OPLOC4, ClientPacketId.OPLOC5];
const OPOBJS = [ClientPacketId.OPOBJ1, ClientPacketId.OPOBJ2, ClientPacketId.OPOBJ3, ClientPacketId.OPOBJ4, ClientPacketId.OPOBJ5];

/** Splits a batch of TSPS-encoded packets (PacketWriter's flush, no ISAAC) and sends each as its 242 packet. */
export function translateTspsPackets(bytes: Uint8Array, send: Send, unknown: (opcode: number) => void, toServer: (component: number) => number): void {
    const buf = new Buf(bytes);
    while (buf.remaining > 0) {
        const opcode = buf.g1();
        const length = getPacketLength(opcode);
        const size = length === -1 ? buf.g1() : length === -2 ? buf.g2() : length;
        if (size === undefined || size < 0) {
            unknown(opcode);
            return;
        }
        const payload = new Buf(buf.gdata(size));
        const spec = TSPS_LAYOUTS[opcode as ClientPacketId];
        const f: Fields = {};
        if (spec) for (const [name, reader] of spec) f[name] = (payload[reader] as () => number).call(payload);
        if (!encode(opcode, f, payload, send, (uid) => toServer(serverUid(uid)))) unknown(opcode);
    }
}

const DYNAMIC_CHILD = 0x8000;

/**
 * TSPS gives a CS2-created component a runtime uid of its own (child id 0x8000 and up); the game,
 * like the real client, knows it as its parent component with the slot.
 */
export function serverUid(uid: number): number {
    if ((uid & 0xffff) < DYNAMIC_CHILD) return uid;
    const widget = (globalThis as any).__osrsClient?.widgetManager?.widgetByUid?.get(uid);
    return typeof widget?.parentUid === "number" && widget.parentUid !== -1 ? widget.parentUid : uid;
}

function encode(opcode: number, f: Fields, payload: Buf, send: Send, component: (uid: number) => number): boolean {
    const ctrl = f.ctrl ? 1 : 0;
    if (f.widget !== undefined) f.widget = component(f.widget);
    const ifButton = IF_BUTTON_OPS[opcode as ClientPacketId];
    if (ifButton !== undefined) {
        const widget = component(payload.g4());
        const slot = payload.g2();
        const obj = payload.g2();
        send(PROT.IF_BUTTONX, new Out().p4(widget).p2(slot).p2(obj).p1(ifButton).toBytes());
        return true;
    }
    const player = OPPLAYERS.indexOf(opcode);
    if (player >= 0) {
        send(PROT.OPPLAYER[player], opPlayer(player + 1, f.index, ctrl));
        return true;
    }
    const npc = OPNPCS.indexOf(opcode);
    if (npc >= 0) {
        send(PROT.OPNPC[npc], opNpc(npc + 1, f.index, ctrl, 0));
        return true;
    }
    const loc = OPLOCS.indexOf(opcode);
    if (loc >= 0) {
        send(PROT.OPLOC[loc], opLoc(loc + 1, f.id, f.x, f.z, ctrl, 0));
        return true;
    }
    const obj = OPOBJS.indexOf(opcode);
    if (obj >= 0) {
        send(PROT.OPOBJ[obj], opObj(obj + 1, f.id, f.x, f.z, ctrl, 0));
        return true;
    }
    switch (opcode) {
        case ClientPacketId.MOVE_GAMECLICK:
            send(PROT.MOVE_GAMECLICK, new Out().p1Alt2(f.ctrl).p2(f.x).p2Alt2(f.z).toBytes());
            return true;
        case ClientPacketId.EXAMINE_NPC:
            send(PROT.OPNPC6, new Out().p2(f.id).toBytes());
            return true;
        case ClientPacketId.EXAMINE_LOC:
            send(PROT.OPLOC6, new Out().p2Alt1(f.id).toBytes());
            return true;
        case ClientPacketId.IF_BUTTON:
            send(PROT.IF_BUTTON, new Out().p4(f.widget).toBytes());
            return true;
        case ClientPacketId.IF_BUTTONX:
            send(PROT.IF_BUTTONX, new Out().p4(f.widget).p2(f.slot).p2(f.obj).p1(f.op).toBytes());
            return true;
        case ClientPacketId.IF_BUTTON_SUB:
            send(PROT.IF_SUBOP, new Out().p4(f.widget).p2(f.slot).p2(f.obj).p1(f.op).p1(f.subop).toBytes());
            return true;
        case ClientPacketId.RESUME_PAUSEBUTTON:
            send(PROT.RESUME_PAUSEBUTTON, new Out().p2Alt2(f.sub).p4Alt3(f.widget).toBytes());
            return true;
        case ClientPacketId.IF_CLOSE:
            send(PROT.CLOSE_MODAL, new Uint8Array(0));
            return true;
        default:
            return false;
    }
}

export function opPlayer(op: number, index: number, ctrl: number): Uint8Array {
    const o = new Out();
    switch (op) {
        case 1: return o.p1Alt1(ctrl).p2(index).toBytes();
        case 2: return o.p1Alt2(ctrl).p2(index).toBytes();
        case 3: return o.p2Alt2(index).p1(ctrl).toBytes();
        case 4: return o.p1Alt1(ctrl).p2(index).toBytes();
        case 5: return o.p1Alt3(ctrl).p2Alt2(index).toBytes();
        case 6: return o.p2Alt1(index).p1Alt2(ctrl).toBytes();
        case 7: return o.p1Alt3(ctrl).p2(index).toBytes();
        default: return o.p2Alt2(index).p1Alt3(ctrl).toBytes();
    }
}

export function opNpc(op: number, index: number, ctrl: number, subop: number): Uint8Array {
    const o = new Out();
    switch (op) {
        case 1: return o.p1Alt3(ctrl).p2(index).p1Alt2(subop).toBytes();
        case 2: return o.p1Alt3(ctrl).p2Alt1(index).p1Alt1(subop).toBytes();
        case 3: return o.p1Alt1(ctrl).p2(index).p1Alt1(subop).toBytes();
        case 4: return o.p1Alt3(ctrl).p1Alt3(subop).p2(index).toBytes();
        default: return o.p1Alt3(subop).p1(ctrl).p2Alt2(index).toBytes();
    }
}

export function opLoc(op: number, id: number, x: number, z: number, ctrl: number, subop: number): Uint8Array {
    const o = new Out();
    switch (op) {
        case 1: return o.p2Alt3(z).p1Alt3(ctrl).p1Alt2(subop).p2Alt2(id).p2Alt2(x).toBytes();
        case 2: return o.p2(id).p2(z).p2Alt2(x).p1(subop).p1Alt1(ctrl).toBytes();
        case 3: return o.p2(id).p1(ctrl).p2Alt1(z).p2(x).p1Alt3(subop).toBytes();
        case 4: return o.p1Alt1(ctrl).p2Alt1(x).p2Alt1(z).p1Alt3(subop).p2(id).toBytes();
        default: return o.p2Alt1(id).p1Alt3(ctrl).p2(z).p1(subop).p2(x).toBytes();
    }
}

/** OPOBJ1-5_V2, as rsprot's OpObjNV2Decoder reads them. */
export function opObj(op: number, id: number, x: number, z: number, ctrl: number, subop: number): Uint8Array {
    const o = new Out();
    switch (op) {
        case 1: return o.p1Alt3(ctrl).p2(x).p1Alt1(subop).p2Alt1(id).p2(z).toBytes();
        case 2: return o.p2Alt2(z).p2Alt2(id).p1(ctrl).p1(subop).p2Alt2(x).toBytes();
        case 3: return o.p2Alt2(z).p1Alt2(subop).p2Alt1(id).p1Alt1(ctrl).p2Alt3(x).toBytes();
        case 4: return o.p2Alt2(id).p1(subop).p1Alt1(ctrl).p2Alt2(x).p2Alt2(z).toBytes();
        default: return o.p2(id).p2(x).p1(subop).p2Alt3(z).p1(ctrl).toBytes();
    }
}

export function clientCheat(command: string): Uint8Array {
    return new Out().pjstr(command).p1(0).toBytes();
}

export function messagePublic(text: string, colour: number, effect: number, pattern?: number[]): Uint8Array | undefined {
    const huffman = getPlayerSyncHuffman();
    if (!huffman) return undefined;
    const o = new Out().p1(0).p1(colour).p1(effect);
    if (colour >= 13 && colour <= 20 && pattern) o.pdata(pattern.slice(0, colour - 12));
    const raw = new Uint8Array(text.length);
    for (let i = 0; i < text.length; i++) raw[i] = text.charCodeAt(i) & 0xff;
    const packed = new Uint8Array(raw.length * 4 + 8);
    const length = raw.length;
    let lengthBytes: number[];
    if (length < 128) lengthBytes = [length];
    else lengthBytes = [((length + 0x8000) >> 8) & 0xff, (length + 0x8000) & 0xff];
    const n = huffman.compress(raw, 0, raw.length, packed, 0);
    return o.pdata(lengthBytes).pdata(packed.subarray(0, n)).toBytes();
}

/** The packets for an item used on something and for a drag, in the orders rsprot's 242 decoders read them. */
export type Held = { widget: number; slot: number; obj: number };

export function ifButtonT(selected: Held, target: Held): Uint8Array {
    return new Out().p4(target.widget).p2Alt2(selected.obj).p4Alt2(selected.widget).p2Alt2(selected.slot)
        .p2Alt1(target.slot).p2(target.obj).toBytes();
}

export function ifButtonD(selected: Held, target: Held): Uint8Array {
    return new Out().p2(target.obj).p2Alt3(selected.slot).p2Alt2(selected.obj).p4(target.widget)
        .p2Alt2(target.slot).p4Alt2(selected.widget).toBytes();
}

export function opNpcT(index: number, ctrl: number, held: Held): Uint8Array {
    return new Out().p1Alt2(ctrl).p2Alt3(held.obj).p4Alt3(held.widget).p2(held.slot).p2Alt1(index).toBytes();
}

export function opPlayerT(index: number, ctrl: number, held: Held): Uint8Array {
    return new Out().p1Alt2(ctrl).p4Alt3(held.widget).p2Alt2(held.obj).p2Alt2(held.slot).p2Alt2(index).toBytes();
}

export function opLocT(id: number, x: number, z: number, ctrl: number, held: Held): Uint8Array {
    return new Out().p2Alt1(x).p4Alt2(held.widget).p2Alt1(z).p1(ctrl).p2Alt3(held.obj).p3Alt2(id).p2Alt2(held.slot).toBytes();
}

export function opObjT(id: number, x: number, z: number, ctrl: number, held: Held): Uint8Array {
    return new Out().p2(held.obj).p4Alt1(held.widget).p2Alt2(z).p2Alt1(held.slot).p2Alt2(id).p1Alt2(ctrl).p2Alt2(x).toBytes();
}
