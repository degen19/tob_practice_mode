import assert from "node:assert/strict";
import {
    CustomSwap, darkerEntryToString, darkerPresetsToString, darkerTwice, entryToSwap, loadSwaps, nyloTypeOf,
    parseDarkerEntries, parseDarkerPresets, parseFontColors, spawnName, standardize, ticksToTime,
} from "./nyloer";

// Dim entries: wave:offset, the execution override, the size flags; malformed tokens are skipped.
const entries = parseDarkerEntries("5:2, 7:0:9:-1, 3:1:3:1:0:1, junk, 4");
assert.equal(entries.length, 3);
assert.deepEqual(entries[0], { wave: 5, offset: 2, triggerWave: 5, triggerOffset: 2, executionOverride: false, dimSmalls: true, dimBigs: true });
assert.deepEqual(entries[1], { wave: 7, offset: 0, triggerWave: 9, triggerOffset: -1, executionOverride: true, dimSmalls: true, dimBigs: true });
assert.deepEqual(entries[2], { wave: 3, offset: 1, triggerWave: 3, triggerOffset: 1, executionOverride: true, dimSmalls: false, dimBigs: true });
assert.deepEqual(entries.map(darkerEntryToString), ["5:2", "7:0:9:-1", "3:1:3:1:0:1"]);
assert.equal(darkerEntryToString({ ...entries[0], dimBigs: false }), "5:2:5:2:1:0");

// Presets round-trip; a token with no name bar is dropped.
const presets = parseDarkerPresets("Trio|5:2,7:0:9:-1;bad;Duo| 3:1 ");
assert.deepEqual(presets.map((p) => [p.name, p.entries.length]), [["Trio", 2], ["Duo", 1]]);
assert.equal(darkerPresetsToString(presets), "Trio|5:2,7:0:9:-1;Duo|3:1");

// Font colours by wave-style, opaque, as Color.decode.
const colors = parseFontColors("0:mage:#00FFFF, 12:melee:0xff0000, x:range:#fff, 3:range");
assert.deepEqual([...colors], [["0-mage", 0xff00ffff], ["12-melee", 0xffff0000]]);

// Color.darker twice: x0.7 truncated each time, alpha kept.
assert.equal(darkerTwice(0xffffffff), 0xff7c7c7c);
assert.equal(darkerTwice(0x8000ff00), 0x80007c00);

assert.equal(ticksToTime(0), "");
assert.equal(ticksToTime(1), "0:00.6");
assert.equal(ticksToTime(100), "1:00.0");
assert.equal(ticksToTime(347), "3:28.2");

assert.equal(nyloTypeOf(8342), "melee");
assert.equal(nyloTypeOf(10801), "range");
assert.equal(nyloTypeOf(8353), "mage");
assert.equal(nyloTypeOf(8355), undefined);
assert.equal(spawnName(46, 25, 1), "EAST NORTH");
assert.equal(spawnName(46, 25, 2), "EAST BIG");
assert.equal(spawnName(20, 20, 1), "SPLIT");

assert.equal(standardize("<col=ffff00>Nylocas Hagios<col=ff00>  (level-162)"), "nylocas hagios  (level-162)");

// Swap matching: wildcards are a full match; *x* contains; the latest matching line wins, the top entry kept on ties.
const s = CustomSwap.fromString("attack,nylocas hagios*162*");
assert.equal(s.matches("attack", "nylocas hagios  (level-162)", "", ""), true);
assert.equal(s.matches("attack", "nylocas hagios  (level-260)", "", ""), false);
assert.equal(CustomSwap.fromString("/walk here,*").matches("walk here", "", "", ""), false);
const menu = [
    { option: "Attack", target: "<col=ffff00>Nylocas Ischyros<col=ff00>  (level-162)" },
    { option: "Attack", target: "<col=ffff00>Nylocas Hagios<col=ff00>  (level-162)" },
    { option: "Walk here", target: "" },
];
const mage = loadSwaps("attack,nylocas ischyros*162*\nattack,nylocas hagios*162*", false);
assert.equal(entryToSwap(menu, mage), 1);
assert.equal(entryToSwap(menu, loadSwaps("attack,nylocas hagios*162*\nattack,nylocas ischyros*162*", false)), 0);
assert.equal(entryToSwap([{ option: "Walk here", target: "" }], mage), -1);
assert.equal(mage.length, 5, "non-shift lists get the spec and quick-prayer swaps");
assert.equal(loadSwaps("/walk here,*\n\n", true).length, 1);

console.log("nyloer logic: ok");
