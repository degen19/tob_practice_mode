// A 4-tick weapon attacking, then Spellbook Swap clicked as the swing shows (the server has it the tick after): stalled
// for 3, and the next swing comes 4 ticks after the last, the stall ending as the weapon's timer does (the owner: claws
// on 1 and SBS clicked, stalled 2-4, claws again on 5).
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
        // the line for tick c arrives as c+1 starts: sent as a swing shows, the click is the server's next tick
        if (cast < 0 && attacks.length >= 2 && attacks.length < 4 && c === attacks[attacks.length - 1].c) {
            client.ifButtonX(sbs, 65535, 65535, 3);
            cast = c + 1;
        }
    }
}
const swings = ticks.filter((t) => t.seq !== 65535 && t.seq !== -1).map((t) => `${t.c}:${t.seq}`);
const swing = ticks.find((t) => t.seq !== 65535 && t.seq !== -1)?.seq;
const at = (c) => ticks.find((t) => t.c === c);
const ok = cast > 0 && at(cast - 1)?.seq === swing && at(cast + 3)?.seq === swing && [0, 1, 2].every((i) => at(cast + i)?.seq !== swing);
report("sbs clicked as a swing shows: the next swing 4 ticks after it", ok, `cast on tick ${cast}; seqs ${swings.join(" ")}; delayed ${ticks.filter((t) => t.delayed).map((t) => t.c).join(",")}`);
process.exit(0);
