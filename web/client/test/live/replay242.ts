// Decodes a capture242.mjs session with the overlay's 242 decoders, after fetch-upstream.mjs:
// node web/client/upstream/client/node_modules/tsx/dist/cli.mjs web/client/test/live/replay242.ts <capture.json>
// Exits non-zero if any packet fails to decode or leaves bytes over.
import { readFileSync } from "node:fs";
import { Inbound } from "../../upstream/client/network/osrs242/inbound";
import { NpcInfo242 } from "../../upstream/client/network/osrs242/NpcInfo242";
import { PlayerInfo242 } from "../../upstream/client/network/osrs242/PlayerInfo242";

const { index, packets } = JSON.parse(readFileSync(process.argv[2], "utf8"));
const world = { baseX: 0, baseY: 0, level: 0, npcOrigin: { x: 0, z: 0, level: 0 } };
const inbound = new Inbound(world, index);
const players = new PlayerInfo242();
const npcs = new NpcInfo242(() => ({ recolours: 0, retextures: 0 }));
const counts: Record<string, number> = {};
const untranslated: Record<string, number> = {};
const add = (key: string, n = 1) => (counts[key] = (counts[key] ?? 0) + n);
const failures: string[] = [];

for (const [name, bytes] of packets as Array<[string, number[]]>) {
    const data = Uint8Array.from(bytes);
    try {
        if (name === "PLAYER_INFO") {
            const frame = players.decode(data, world.baseX, world.baseY, inbound.tick, 0);
            add("player_info");
            add("player movements", frame.movements.length);
            add("player spawns", frame.spawns.length);
            add("player update blocks", frame.updateBlocks.size);
            continue;
        }
        if (name === "NPC_INFO_SMALL_V6" || name === "NPC_INFO_LARGE_V6") {
            const frame = npcs.decode(data, name === "NPC_INFO_LARGE_V6", world.npcOrigin, 0);
            add("npc_info");
            add("npc spawns", frame.spawns.length);
            add("npc movements", frame.movements.length);
            continue;
        }
        const translated = inbound.translate(name, data);
        if (!translated) {
            untranslated[name] = (untranslated[name] ?? 0) + 1;
            continue;
        }
        if (translated.gpiInit) players.init(index, translated.gpiInit.localCoord, translated.gpiInit.lowRes);
        for (const message of translated.messages) add(message.type + (message.payload?.action ? `:${message.payload.action}` : ""));
    } catch (err) {
        failures.push(`${name} (${data.length} bytes): ${(err as Error).message}`);
    }
}
console.log(JSON.stringify({ packets: packets.length, counts, untranslated, failures }, null, 1));
process.exit(failures.length === 0 ? 0 : 1);
