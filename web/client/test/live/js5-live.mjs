// node web/client/test/live/js5-live.mjs ws://127.0.0.1:43595 242
// Against a running server and relay: the JS5 handshake, the master index, every reference table.
import { GameSocket } from "../../src/net/socket.js";
import { Js5 } from "../../src/net/js5.js";
import { decompress } from "../../src/cache/container.js";
import { parseMasterIndex, parseReferenceTable } from "../../src/cache/index.js";

const [url = "ws://127.0.0.1:43595", revision = "242"] = process.argv.slice(2);
const started = performance.now();
const socket = await GameSocket.open(url);
const js5 = await Js5.connect(socket, Number(revision));
const archives = parseMasterIndex(await decompress(await js5.request(255, 255)));
let groups = 0;
let bytes = 0;
for (let i = 0; i < archives.length; i++) {
  if (archives[i].crc === 0) continue;
  const container = await js5.request(255, i);
  bytes += container.length;
  groups += parseReferenceTable(await decompress(container)).groups.length;
}
const table2 = parseReferenceTable(await decompress(await js5.request(255, 2)));
const someGroup = table2.groups[0];
const data = await decompress(await js5.request(2, someGroup.id));
console.log(JSON.stringify({ archives: archives.length, groups, indexBytes: bytes, configGroup: someGroup.id, configBytes: data.length, ms: Math.round(performance.now() - started) }));
socket.close();
