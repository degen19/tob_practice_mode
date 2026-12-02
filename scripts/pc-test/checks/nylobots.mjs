// Bot Nylocas rooms at 1, 2 and 3 for the pillar-wear measures: each runs to its end; the server records them.
import { connect, wait } from "./lib.mjs";
const tree = process.argv[2];
const sizes = (process.env.NYLO_SIZES || "1,2,3").split(",");
const c = await connect(tree, "pillarwatch");
await wait(1500);
for (const size of sizes) {
    c.clear();
    c.cheat(`nylo${size} bots`);
    await wait(5000);
    console.log(`nylo${size} start: ${c.messages.join(" | ")}`);
    await wait(325000);
    c.cheat("tob stop");
    await wait(4000);
}
console.log("done");
process.exit(0);
