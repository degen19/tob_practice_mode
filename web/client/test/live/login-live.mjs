// node web/client/test/live/login-live.mjs <ws-url> <revision> <modulus-hex> <username> <password> [seconds]
// Logs in through the relay as the browser client does, then reads the game stream for a while.
import { GameSocket } from "../../src/net/socket.js";
import { Js5 } from "../../src/net/js5.js";
import { decompress } from "../../src/cache/container.js";
import { parseMasterIndex } from "../../src/cache/index.js";
import { login } from "../../src/net/login.js";
import { GameStream, readMessageGame } from "../../src/net/game.js";

const [url, rev, modulus, username, password, seconds = "5"] = process.argv.slice(2);
const revision = Number(rev);
const js5Socket = await GameSocket.open(url);
const js5 = await Js5.connect(js5Socket, revision);
const crcs = parseMasterIndex(await decompress(await js5.request(255, 255))).map((a) => a.crc | 0);
js5Socket.close();

const socket = await GameSocket.open(url);
const session = await login(socket, { revision, modulus, username, password, crcs });
const stream = new GameStream(socket, session.inCipher, session.outCipher);
const counts = {};
const messages = [];
const until = Date.now() + Number(seconds) * 1000;
let packets = 0;
try {
  while (Date.now() < until) {
    const packet = await Promise.race([stream.next(), new Promise((r) => setTimeout(() => r(null), until - Date.now()))]);
    if (!packet) break;
    packets++;
    counts[packet.name] = (counts[packet.name] ?? 0) + 1;
    if (packet.name === "MESSAGE_GAME") messages.push(readMessageGame(packet.payload).text);
  }
} finally {
  stream.close();
}
console.log(JSON.stringify({ loggedIn: true, index: session.index, member: session.member, packets, kinds: Object.keys(counts).length,
  playerInfo: counts.PLAYER_INFO ?? 0, seconds: Number(seconds), rebuild: counts.REBUILD_NORMAL_V2 ?? 0, messages: messages.slice(0, 2) }));
