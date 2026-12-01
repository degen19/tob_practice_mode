// ::tob maiden, then Pass on the barrier just west of the start tile: it must answer (the ready question), never
// "Nothing interesting happens".
import { connect, report, wait, DM_DEFAULT } from "./lib.mjs";
const BARRIER = 32755; // loc.tob_arena_barrier
const client = await connect(process.argv[2], "barriertest");
client.cheat("tob maiden");
await wait(8000);
const pos = await client.pos();
if (!pos) { report("maiden barrier", false, "no position after ::tob maiden"); process.exit(0); }
client.clear();
client.opLoc1(BARRIER, pos.x - 1, pos.z);
await wait(4000);
const answered = client.packets.has("IF_OPENSUB") && !client.messages.includes(DM_DEFAULT);
report("maiden barrier answers", answered, `messages: ${client.messages.join(" | ") || "none"}`);
process.exit(0);
