import assert from "node:assert/strict";
import { decodePartySpec, decodeSpecTarget } from "../tobplugins/serverData";
import { SpecCounters, specTooltipLine, SPECIAL_WEAPONS, thresholdMessage, thresholdReached } from "./specialWeapons";

const DWH = 0, BGS = 3;
const c = new SpecCounters();
c.add(DWH, 50, 7, "You");
c.add(DWH, 41, 7, "x1_w2");
c.add(BGS, 60, 7, "x2_w2");
c.add(BGS, 45, 7, "x2_w2");
assert.equal(c.counters.get(DWH)?.count, 2);
assert.equal(c.counters.get(BGS)?.count, 105);
assert.equal(c.tooltip(c.counters.get(DWH)!), "Dragon Warhammer special has hit 2 times.</br>You: Dragon Warhammer special has hit 1 time.</br>x1_w2: Dragon Warhammer special has hit 1 time.");
assert.equal(specTooltipLine(SPECIAL_WEAPONS[BGS], 105), "Bandos Godsword special has hit 105 total.");
c.add(DWH, 30, 9, "You");
assert.equal(c.counters.size, 1, "a new target starts over");
assert.equal(c.counters.get(DWH)?.count, 1);
c.npcDied(8);
assert.equal(c.counters.size, 1);
c.npcDied(9);
assert.equal(c.counters.size, 0);

const v = 5 | (77 << 11) | (3 << 22) | (9 << 26);
assert.deepEqual(decodePartySpec(v), { index: 5, damage: 77, weapon: 3, serial: 9 });
assert.equal(decodeSpecTarget(1234 | (9 << 16), 9), 1234);
assert.equal(decodeSpecTarget(1234 | (8 << 16), 9), undefined);
assert.equal(decodePartySpec(0), undefined);
assert.equal(SPECIAL_WEAPONS.length, 14);

// defence drain (values from Java's float maths) and misses
const EM = 10;
const d = new SpecCounters();
assert.equal(d.add(DWH, 0, 3, "You"), undefined, "a miss counts nothing");
assert.equal(d.counters.size, 0);
assert.equal(d.drain, 1);
d.add(DWH, 40, 3, "You");
assert.equal(d.drainText(), "30%");
d.add(DWH, 22, 3, "x1_w2");
assert.equal(d.drainText(), "51%");
d.add(EM, 60, 3, "You");
assert.equal(d.drainText(), "68%");
assert.equal(d.drainWeapon, DWH, "the infobox shows the first draining weapon");
d.add(BGS, 50, 3, "You");
assert.equal(d.drainText(), "68%", "the BGS isn't counted here");
d.add(EM, 0, 4, "You");
assert.equal(d.drain, 1, "a spec on a new NPC, even a miss, starts over");
const e = new SpecCounters();
for (const want of ["35%", "57%", "72%"]) { e.add(EM, 10, 1, "You"); assert.equal(e.drainText(), want); }

assert.equal(thresholdReached(0, 99), false);
assert.equal(thresholdReached(2, 1), false);
assert.equal(thresholdReached(2, 2), true);
assert.equal(thresholdReached(2, 3), true);
assert.equal(thresholdMessage(SPECIAL_WEAPONS[DWH]), "Dragon Warhammer special attack threshold reached!");
console.log("special counter: ok");
