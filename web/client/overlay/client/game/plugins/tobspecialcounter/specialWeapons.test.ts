import assert from "node:assert/strict";
import { decodePartySpec, decodeSpecTarget } from "../tobplugins/serverData";
import { SpecCounters, specTooltipLine, SPECIAL_WEAPONS } from "./specialWeapons";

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
console.log("special counter: ok");
