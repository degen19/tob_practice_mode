import assert from "node:assert/strict";
import { decodePartyPing, memberColor, pingSlot } from "./serverData";

const tile = 10304 | (4416 << 14) | (1 << 28);
assert.deepEqual(decodePartyPing(tile, 37 | (5 << 11)), { index: 37, serial: 5, x: 10304, y: 4416, plane: 1 });
assert.equal(decodePartyPing(tile, 37), undefined);

assert.equal(pingSlot(52), 52);
assert.equal(pingSlot(255), 255);
assert.equal(pingSlot(256), 0);

// ColorUtil.fromObject(name), the values from Java
assert.equal(memberColor("Zezima"), 0xa100ff);
assert.equal(memberColor("a"), 0x62ff00);
assert.equal(memberColor("pluginbot1x"), 0xff0037);
assert.equal(memberColor("X1_w1"), 0x00ffaa);
console.log("serverData ok");

import { RoomAttemptWatch } from "./serverData";
const client = { value: 0, varManager: { getVarp: (id: number) => (id === 7980 ? client.value : 0) } };
const watch = new RoomAttemptWatch();
assert.equal(watch.changed(client), false);
assert.equal(watch.changed(client), false);
client.value = 1;
assert.equal(watch.changed(client), true);
assert.equal(watch.changed(client), false);
watch.forget();
client.value = 2;
assert.equal(watch.changed(client), false);
console.log("room attempt ok");
