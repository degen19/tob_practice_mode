// Spectating: one player raids, another spectates them unseen (::spectate), then stops and is back in the lobby.
import { connect, report, wait } from "./lib.mjs";
const tree = process.argv[2];
const raider = await connect(tree, "specraider");
const watcher = await connect(tree, "specwatch");
await wait(2000);
raider.cheat("tob maiden");
await wait(3000);
const raiderAt = await raider.pos();

watcher.clear();
watcher.cheat("spectate specraider");
await wait(3000);
const joined = watcher.messages.join(" | ");
const watcherAt = await watcher.pos();
report("spectate joins the raid", /You're spectating/.test(joined), joined || "no messages");
report("spectator lands beside the raid", !!(raiderAt && watcherAt && Math.abs(raiderAt.x - watcherAt.x) < 20 && Math.abs(raiderAt.z - watcherAt.z) < 20), `raider ${JSON.stringify(raiderAt)} watcher ${JSON.stringify(watcherAt)}`);

watcher.clear();
watcher.cheat("tob maiden");
await wait(2000);
report("a spectator can't start a raid of their own", !/Pass the barrier/.test(watcher.messages.join(" ")), watcher.messages.join(" | ") || "no messages");

watcher.clear();
watcher.cheat("spectate");
await wait(3000);
const stopped = watcher.messages.join(" | ");
const back = await watcher.pos();
report("stopping returns to the lobby", /stop spectating/.test(stopped) && !!back && !!raiderAt && Math.abs(back.x - raiderAt.x) > 100, `${stopped} at ${JSON.stringify(back)}`);
console.log("done");
process.exit(0);
