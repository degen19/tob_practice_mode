// node tools/two-worlds/hop.mjs <tree> <cut file>: hops between the two test worlds test.ps1 started, through the World
// Switcher as RuneLite clicks it, and checks nothing is lost or doubled. Prints PASS / FAIL lines.
import { readFileSync, writeFileSync, rmSync } from "node:fs";
import { createHash } from "node:crypto";
import { join } from "node:path";
import { GameSocket } from "../../web/client/src/net/socket.js";
import { Js5 } from "../../web/client/src/net/js5.js";
import { decompress } from "../../web/client/src/cache/container.js";
import { parseMasterIndex } from "../../web/client/src/cache/index.js";
import { login } from "../../web/client/src/net/login.js";
import { GameStream, readMessageGame, VAR_BYTE } from "../../web/client/src/net/game.js";

const [tree, cut] = process.argv.slice(2);
const Base = globalThis.WebSocket;
globalThis.WebSocket = class extends Base {
    constructor(u, p) { super(u, { protocols: p, headers: { origin: "http://127.0.0.1:8000" } }); }
};
const UK = { id: 255, url: "ws://127.0.0.1:43695" };
const US = { id: 256, url: "ws://127.0.0.1:43795" };
const revision = 242;
const modulus = /Modulus:\s*([0-9a-fA-F]+)/.exec(readFileSync(join(tree, ".data", "client.key"), "utf8"))[1];
const LOGOUT_TAB_SWITCHER = 11927555;
const SWITCHER_WORLDS = 4522002;
const WHIP = 4151;
const NO_OBJ = 0xffff;
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
let failed = 0;
const report = (name, ok, detail = "") => { if (!ok) failed++; console.log(`${ok ? "PASS" : "FAIL"} ${name}${detail === "" ? "" : `: ${detail}`}`); };

/** The login's proof of work on Node's own SHA-256: the browser's takes longer than the server waits. */
function solveProof(version, difficulty, salt) {
    const base = version.toString(16) + difficulty.toString(16) + salt;
    for (let nonce = 0n; ; nonce++) {
        const hash = createHash("sha256").update(base + nonce.toString(16)).digest();
        if (hash.readUInt32BE(0) >>> (32 - difficulty) === 0) return nonce;
    }
}

const crcsOf = {};
async function connect(world, username) {
    if (!crcsOf[world.id]) {
        const socket = await GameSocket.open(world.url);
        const js5 = await Js5.connect(socket, revision);
        crcsOf[world.id] = parseMasterIndex(await decompress(await js5.request(255, 255))).map((a) => a.crc | 0);
        socket.close();
    }
    const socket = await GameSocket.open(world.url);
    let started = Date.now();
    const session = await login(socket, { revision, modulus, username, password: "testtest1", crcs: crcsOf[world.id], solve: solveProof, onProof: () => { started = Date.now(); } });
    const stream = new GameStream(socket, session.inCipher, session.outCipher);
    const client = { took: Date.now() - started, messages: [], full: [], transfer: null, closed: false };
    client.ended = (async () => {
        try {
            for (;;) {
                const p = await stream.next();
                if (p.name === "MESSAGE_GAME") client.messages.push(readMessageGame(p.payload).text);
                if (p.name === "UPDATE_INV_FULL") client.full.push(Array.from(p.payload.data));
                if (p.name === "LOGOUT_TRANSFER") client.transfer = Buffer.from(p.payload.data).toString("latin1");
            }
        } catch (e) {
            client.why = e.message;
        }
        client.closed = true;
    })();
    client.cheat = (text) => {
        const bytes = new TextEncoder().encode(text);
        const payload = new Uint8Array(bytes.length + 2);
        payload.set(bytes);
        stream.send(23, payload, VAR_BYTE);
    };
    const button = (widget, slot) => stream.send(71, new Uint8Array([
        (widget >>> 24) & 255, (widget >> 16) & 255, (widget >> 8) & 255, widget & 255, (slot >> 8) & 255, slot & 255, NO_OBJ >> 8, NO_OBJ & 255, 1,
    ]));
    client.openSwitcher = () => button(LOGOUT_TAB_SWITCHER, 0xffff);
    client.hop = (to) => button(SWITCHER_WORLDS, to.id);
    /** How many whips the inventories sent at login hold: the id as rsprot may write it (either order, 128 added to the low byte or not). */
    client.whips = () => {
        const id = WHIP + 1;
        const high = id >> 8;
        const low = id & 255;
        const added = (low + 128) & 255;
        const count = (payload, a, b) => payload.reduce((n, byte, k) => n + (byte === a && payload[k + 1] === b ? 1 : 0), 0);
        return Math.max(0, ...client.full.map((p) => Math.max(count(p, high, low), count(p, low, high), count(p, high, added), count(p, added, high))));
    };
    client.close = () => stream.close();
    return client;
}

async function hop(client, name, from, to) {
    client.openSwitcher();
    await wait(700);
    client.hop(to);
    await Promise.race([client.ended, wait(20000)]);
    if (!client.transfer?.includes(to === US ? "localhost" : "127.0.0.1")) report(`the client is sent on to world ${to.id}`, false, `transfer ${client.transfer}, closed ${client.closed} (${client.why}), ${client.messages.slice(-3).join(" | ")}`);
    return connect(to, name);
}

// letters the name filter finds no words in
const player = `rover${Array.from({ length: 4 }, () => "bdmnrv"[Math.floor(Math.random() * 6)]).join("")}`;
let here = await connect(UK, player);
await wait(3000);
report("a new account logs in on the first world", true, `${here.took} ms`);
let there = await connect(US, `${player}b`);
await wait(3000);
report("a new account logs in on the linked world", true, `${there.took} ms`);

let carried = here.whips();
let on = UK;
const times = [];
for (let i = 1; i <= 12; i++) {
    here.cheat(`item ${WHIP}`);
    await wait(700);
    const to = on === UK ? US : UK;
    here = await hop(here, player, on, to);
    times.push(`${to.id}: ${here.took}`);
    on = to;
    await wait(2500);
    const now = here.whips();
    report(`hop ${i} to world ${to.id} carries everything, once`, now === carried + 1, `${carried} + 1 -> ${now}`);
    carried = now;
}
console.log(`login after a hop (ms) ${times.join(", ")}`);

const other = on === UK ? US : UK;
const asked = Date.now();
const second = await connect(other, player).then((c) => { c.close(); return "let in"; }, (e) => e.message);
report("no second login while online on the other world", second !== "let in", `${second} (${Date.now() - asked} ms, its proof of work included)`);
report("the first login is still there", !here.closed);

for (let i = 1; i <= 5; i++) {
    const name = `${player}${"mnrvd"[i - 1]}m`;
    const both = await Promise.allSettled([connect(UK, name), connect(US, name)]);
    const inNow = both.filter((r) => r.status === "fulfilled");
    report(`both worlds at once, ${i}: one gets in`, inNow.length === 1, both.map((r) => (r.status === "fulfilled" ? "in" : r.reason.message)).join(" / "));
    for (const r of inNow) r.value.close();
}

const usPlayer = on === US ? here : await hop(here, player, UK, US);
await wait(2500);
usPlayer.cheat(`item ${WHIP}`);
await wait(700);
writeFileSync(cut, "");
console.log("link cut");
usPlayer.cheat(`item ${WHIP}`);
await wait(1500);
usPlayer.close();
await wait(45000);
rmSync(cut);
console.log("link back");
await wait(15000);
const after = await connect(US, player).catch((e) => e.message);
if (typeof after === "string") report("the world picks the link up again", false, after);
else {
    await wait(2500);
    const now = after.whips();
    report("what was gained while the link was down is saved once it's back", now === carried + 2, `${carried} + 2 -> ${now}`);
}
console.log(failed ? `${failed} FAILED` : "ALL PASS");
process.exit(0);
