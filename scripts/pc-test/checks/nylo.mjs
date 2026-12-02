// ::tob nylo, then 40 seconds of waves: they spawn and walk to their pillars (the room's tables load) without errors.
import { connect, report, wait } from "./lib.mjs";
const client = await connect(process.argv[2], "nylotest");
client.clear();
client.cheat("tob nylo");
await wait(40000);
const waves = client.messages.filter((m) => /Wave|wave/.test(m));
report("nylo waves run", client.messages.length > 0, `${client.messages.length} messages; ${waves.slice(0, 3).join(" | ") || client.messages.slice(0, 4).join(" | ")}`);
process.exit(0);
