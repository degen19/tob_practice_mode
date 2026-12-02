// Bot Nylocas rooms at 1, 2 and 3 for the pillar-wear measures: each runs to its end; the server records them.
import { connect, wait } from "./lib.mjs";
const tree = process.argv[2];
const sizes = (process.env.NYLO_SIZES || "1,2,3").split(",");
for (const size of sizes) {
    const c = await connect(tree, `pillar${size}watch`);
    await wait(2000);
    c.clear();
    c.cheat(`nylo${size} bots`);
    await wait(330000);
    console.log(`nylo${size}: ${c.messages.slice(0, 2).join(" | ")}`);
    c.cheat("tob stop");
    await wait(3000);
}
console.log("done");
process.exit(0);
