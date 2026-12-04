// Headless client for the checks: logs in to the test server through its relay and records what comes back.
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { pathToFileURL } from "node:url";

export const URL = process.env.TEST_WS || "ws://127.0.0.1:43695";
export const DM_DEFAULT = "Nothing interesting happens.";
export const wait = (ms) => new Promise((r) => setTimeout(r, ms));

export async function connect(tree, username, password = "testtest1") {
    if (!globalThis.WebSocket.patchedOrigin) {
        const Base = globalThis.WebSocket;
        globalThis.WebSocket = class extends Base {
            static patchedOrigin = true;
            constructor(u, p) { super(u, { protocols: p, headers: { origin: "http://127.0.0.1:8000" } }); }
        };
    }
    const net = (f) => import(pathToFileURL(join(tree, "web", "client", "src", f)).href);
    const { GameSocket } = await net("net/socket.js");
    const { Js5 } = await net("net/js5.js");
    const { decompress } = await net("cache/container.js");
    const { parseMasterIndex } = await net("cache/index.js");
    const { login } = await net("net/login.js");
    const { GameStream, readMessageGame, VAR_BYTE } = await net("net/game.js");
    const modulus = /Modulus:\s*([0-9a-fA-F]+)/.exec(readFileSync(join(tree, ".data", "client.key"), "utf8"))[1];
    const revision = 242;
    const js5Socket = await GameSocket.open(URL);
    const js5 = await Js5.connect(js5Socket, revision);
    const crcs = parseMasterIndex(await decompress(await js5.request(255, 255))).map((a) => a.crc | 0);
    js5Socket.close();
    const socket = await GameSocket.open(URL);
    const session = await login(socket, { revision, modulus, username, password, crcs });
    const stream = new GameStream(socket, session.inCipher, session.outCipher);
    const client = { messages: [], packets: new Set(), stream };
    (async () => {
        try {
            for (;;) {
                const p = await stream.next();
                client.packets.add(p.name);
                if (p.name === "MESSAGE_GAME") client.messages.push(readMessageGame(p.payload).text);
            }
        } catch {}
    })();
    client.cheat = (text) => {
        const bytes = new TextEncoder().encode(text);
        const payload = new Uint8Array(bytes.length + 2);
        payload.set(bytes);
        stream.send(23, payload, VAR_BYTE);
    };
    client.clear = () => { client.messages.length = 0; client.packets.clear(); };
    /** The player's tile, from ::mypos. */
    client.pos = async () => {
        client.clear();
        client.cheat("mypos");
        await wait(2000);
        const m = /(\d{4,5}) (\d{1,5}) (\d)/.exec(client.messages.join(" "));
        return m ? { x: +m[1], z: +m[2], level: +m[3] } : undefined;
    };
    /** OPLOC1 on loc [id] at [x], [z] (rsprot's OpLoc1 layout). */
    client.opLoc1 = (id, x, z) => stream.send(50, new Uint8Array([
        (z + 128) & 255, (z >> 8) & 255, 128, 0, (id >> 8) & 255, (id + 128) & 255, (x >> 8) & 255, (x + 128) & 255,
    ]));
    /** IF_BUTTONX: [op] on [obj] in [slot] of component [widget] (packed group << 16 | child). */
    client.ifButtonX = (widget, slot, obj, op) => stream.send(71, new Uint8Array([
        (widget >>> 24) & 255, (widget >> 16) & 255, (widget >> 8) & 255, widget & 255,
        (slot >> 8) & 255, slot & 255, (obj >> 8) & 255, obj & 255, op & 255,
    ]));
    await wait(4000);
    return client;
}

export function report(name, ok, detail) {
    console.log(`${ok ? "PASS" : "FAIL"} ${name}${detail ? `: ${detail}` : ""}`);
}
