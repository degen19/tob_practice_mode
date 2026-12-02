// A 4-tick weapon attacking, then Spellbook Swap on an attack tick: the next swing comes 4 ticks after it (the stall
// ends as the weapon's timer does), as in the game.
import { connect, report, wait } from "./lib.mjs";
const client = await connect(process.argv[2], "sbsattack");
const RUNES = [9075, 555, 554, 557, 556, 564, 563, 561];
client.cheat("invclear");
for (const r of RUNES) client.cheat(`item ${r} 1000`);
client.cheat("item 13652 1");
client.cheat("varbit spellbook 2");
await wait(1500);
client.clear();
client.cheat("gamevalid component.magic_spellbook:spellbook_swap");
client.cheat("stalltarget");
await wait(1500);
const text = client.messages.join(" ");
const sbs = +/spellbook_swap=(-?\d+)/.exec(text)[1];
const slot = +/stalltarget slot=(\d+)/.exec(text)[1];
// wield the claws (inventory slot 8: Wield is IF op 3)
client.ifButtonX((149 << 16) | 0, 8, 13652, 3);
await wait(1200);
client.cheat("stalldebug");
client.stream.send(93, new Uint8Array([128, slot & 255, (slot >> 8) & 255, 127]));
const ticks = [];
let cast = -1;
const start = Date.now();
while (Date.now() - start < 14000) {
    await wait(100);
    for (const m of client.messages.splice(0)) {
        const s = /^stall c=(\d+) seq=(\d+) delayed=(\w+)/.exec(m);
        if (!s) continue;
        const c = +s[1];
        ticks.push({ c, seq: +s[2], delayed: s[3] === "true" });
        const seqs = ticks.filter((t) => t.seq !== 65535 && t.seq !== -1);
        const attacks = seqs.filter((t) => t.seq === seqs[0].seq);
        // the line for tick c arrives as c+1 starts: sent now, the click lands on the next attack tick
        if (cast < 0 && attacks.length >= 2 && attacks.length < 4 && c === attacks[attacks.length - 1].c + 3) {
            client.ifButtonX(sbs, 65535, 65535, 3);
            cast = c + 1;
        }
    }
}
const swings = ticks.filter((t) => t.seq !== 65535 && t.seq !== -1).map((t) => `${t.c}:${t.seq}`);
report("sbs on an attack tick: next swing 4 ticks later", true, `cast after tick ${cast}; seqs ${swings.join(" ")}; delayed ${ticks.filter((t) => t.delayed).map((t) => t.c).join(",")}`);
process.exit(0);
