// node web/client/test/live/capture242.mjs <ws-url> <modulus-hex> <user> <password> <seconds> <out.json>
// Logs in through the relay and saves every server packet of the session, for replay242.ts.
import { writeFileSync } from "node:fs";
import { GameSocket } from "../../src/net/socket.js";
import { Js5 } from "../../src/net/js5.js";
import { decompress } from "../../src/cache/container.js";
import { parseMasterIndex } from "../../src/cache/index.js";
import { login } from "../../src/net/login.js";
import { GameStream } from "../../src/net/game.js";

const [url, modulus, username, password, seconds, out] = process.argv.slice(2);
const js5Socket = await GameSocket.open(url);
const js5 = await Js5.connect(js5Socket, 242);
const crcs = parseMasterIndex(await decompress(await js5.request(255, 255))).map((a) => a.crc | 0);
js5Socket.close();

const socket = await GameSocket.open(url);
const session = await login(socket, { revision: 242, modulus, username, password, crcs });
const stream = new GameStream(socket, session.inCipher, session.outCipher);
const packets = [];
const until = Date.now() + Number(seconds) * 1000;
while (Date.now() < until) {
  const packet = await Promise.race([stream.next(), new Promise((r) => setTimeout(() => r(null), until - Date.now()))]);
  if (!packet) break;
  packets.push([packet.name, Array.from(packet.payload.data)]);
}
stream.close();
writeFileSync(out, JSON.stringify({ index: session.index, packets }));
console.log(`${packets.length} packets in ${seconds} s saved to ${out}`);
