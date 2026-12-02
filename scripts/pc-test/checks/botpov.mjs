// Bot POV: a bot trio plays Maiden; a spectator watches the mage through its eyes and is shown its clicks.
import { connect, report, wait } from "./lib.mjs";
const tree = process.argv[2];
const host = await connect(tree, "povleader");
const watcher = await connect(tree, "povviewer");
await wait(1500);
host.clear();
host.cheat("maiden3 bots");
await wait(8000);
console.log("host: " + host.messages.join(" | "));
watcher.clear();
watcher.cheat("spectate any");
await wait(3000);
report("spectating the bot trio", /You're spectating/.test(watcher.messages.join(" ")), watcher.messages.join(" | ") || "no messages");

// the third orb: the trio's mage (tob_hud:2_container)
const ORB2 = (28 << 16) | 24;
watcher.clear();
watcher.ifButtonX(ORB2, 65535, 65535, 1);
await wait(30000);
const seen = [...watcher.packets];
report("watching a bot follows it", seen.includes("CAM_TARGET_V4"), watcher.messages.join(" | "));
report("the bot's clicks are shown", seen.includes("RUNCLIENTSCRIPT") && (seen.includes("HINT_ARROW") || seen.some((p) => p.startsWith("HINT"))), `packets ${seen.join(",")}`);
console.log("done");
process.exit(0);
