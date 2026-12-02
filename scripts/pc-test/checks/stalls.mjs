// How many ticks each stall locks: Spellbook Swap and Humidify 3, Hunter Kit and the commorb 2, NPC Contact 7.
// ::stalldebug prints, at the end of every tick, whether you're still delayed; the first such line is the click's own
// tick, so the locked ticks are one fewer than the lines.
import { connect, report, wait } from "./lib.mjs";
const client = await connect(process.argv[2], "stalltest");
const id = async (gameval) => {
    client.clear();
    client.cheat(`gamevalid ${gameval}`);
    await wait(1200);
    const m = new RegExp(`gamevalid ${gameval.replace(/[.:]/g, "\\$&")}=(-?\\d+)`).exec(client.messages.join(" "));
    return m ? +m[1] : undefined;
};
const INVENTORY = (149 << 16) | 0;
const RUNES = [9075, 555, 554, 557, 556, 564, 563, 561];
client.cheat("invclear");
await wait(800);
for (const r of RUNES) client.cheat(`item ${r} 1000`);
client.cheat("item 229 5");
const orb = await id("obj.slug2_crystal_ball");
client.cheat(`item ${orb} 1`);
client.cheat("varbit spellbook 2");
client.cheat("varbit lunar_contact_lastid 2");
await wait(1500);
const spells = {
    sbs: [await id("component.magic_spellbook:spellbook_swap"), 3, 3],
    humidify: [await id("component.magic_spellbook:humidify"), 1, 3],
    hunterkit: [await id("component.magic_spellbook:hunter_kit"), 1, 2],
    contact: [await id("component.magic_spellbook:npc_contact"), 2, 7],
};
client.cheat("stalldebug");
await wait(1200);
const measure = async (name, click, want) => {
    client.cheat("invclear");
    client.cheat(`item ${orb} 1`);
    client.cheat("item 229 5");
    for (const r of RUNES) client.cheat(`item ${r} 1000`);
    client.cheat("varbit spellbook 2");
    await wait(4000);
    client.clear();
    click();
    await wait(7000);
    const lines = client.messages.filter((m) => m.startsWith("stall c="));
    const flags = lines.map((m) => m.endsWith("true"));
    const first = flags.indexOf(true);
    let locked = 0;
    if (first >= 0) while (flags[first + locked]) locked++;
    locked = Math.max(0, locked - 1);
    report(`${name} locks ${want}`, locked === want, `locked ${locked}; ${flags.slice(0, 12).map((f) => (f ? "X" : ".")).join("")}`);
};
for (const [name, [comp, op, want]] of Object.entries(spells)) {
    await measure(name, () => client.ifButtonX(comp, -1 & 0xffff, -1 & 0xffff, op), want);
}
await measure("commorb", () => client.ifButtonX(INVENTORY, 0, orb, 2), 2);
process.exit(0);
