import assert from "node:assert/strict";
import { NYLOCAS_BOSS_SPAWNING, TOB_NYLOCAS_SUPPORT } from "@runelite/api/gameval/NpcID";
import { TobRegion } from "../../tobplugins/tob";
import { RoomTimers, type TimerSettings } from "./RoomTimers";

let tick = 0;
let players: { x: number; y: number }[] = [];
const chat: string[] = [];
const settings: TimerSettings = { displayRoomTimes: "ALL", displayTimeSplits: true, roomTimeValidation: true, displayTotalTime: true, trackDowns: true };
const timers = new RoomTimers({ tick: () => tick, settings: () => settings, playerRealTiles: () => players, sendChat: (m) => chat.push(m) });
const plain = (s: string) => s.replace(/<[^>]*>/g, "");

// Maiden: the gate line (region 32, 29-32) starts it; each tick's first red crab is a proc.
const MAIDEN_X = (12613 >> 8) << 6, MAIDEN_Y = (12613 & 0xff) << 6;
timers.setRegion(TobRegion.MAIDEN, "a");
tick = 100; players = [{ x: MAIDEN_X + 31, y: MAIDEN_Y + 30 }]; timers.onGameTick(0);
assert.ok(!timers.data.has("Starting Tick"));
tick = 101; players = [{ x: MAIDEN_X + 32, y: MAIDEN_Y + 30 }]; timers.onGameTick(1);
assert.equal(timers.data.findValue("Starting Tick"), 101);
assert.ok(!timers.data.isException());
for (const t of [131, 161, 191]) {
    tick = t;
    timers.onNpcSpawned(1, 0, "Nylocas Matomenos", 2, { x: 0, y: 0 });
    timers.onNpcSpawned(2, 0, "Nylocas Matomenos", 2, { x: 0, y: 0 });
    timers.onGameTick(1);
}
assert.deepEqual(["70s", "50s", "30s"].map((n) => timers.data.findValue(n)), [30, 60, 90]);
tick = 251;
timers.onChatMessage("Wave 'The Maiden of Sugadinti' (Normal Mode) complete!Duration: 1:30.00Total: 1:30.00");
assert.equal(timers.data.findValue("Room"), 150);
assert.equal(plain(chat[0]), "70% - 0:18.0 - 50% - 0:36.0 (0:18.0) - 30% - 0:54.0 (0:18.0)");
assert.equal(plain(chat[1]), "Maiden - Room Complete - 1:30.0 (0:36.0)");
assert.equal(timers.infoBoxes[0].text, "1:30");
assert.equal(timers.infoBoxes[0].tooltip, "70% - 0:18.0</br>50% - 0:36.0 (0:18.0)</br>30% - 0:54.0 (0:18.0)</br>Complete - 1:30.0 (0:36.0)");
assert.equal(timers.totalBox?.text, "1:30");
tick = 260; timers.onGameTick(1);
assert.equal(timers.data.findValue("Room"), 150, "stopped at the wave message");

// Restart room after the clear (tob_room_attempt): Maiden's splits, infobox and total go; the same instance stays.
timers.restartRoom();
assert.equal(timers.data.data.length, 0);
assert.equal(timers.infoBoxes.length, 0);
assert.equal(timers.totalBox, undefined);
assert.equal(timers.data.totalTime, 0);
tick = 300; players = [{ x: MAIDEN_X + 32, y: MAIDEN_Y + 30 }]; timers.onGameTick(1);
assert.equal(timers.data.findValue("Starting Tick"), 300, "the next attempt starts its own clock");
tick = 400;
timers.onChatMessage("Wave 'The Maiden of Sugadinti' (Normal Mode) complete!Duration: 1:00.00Total: 1:00.00");
assert.equal(timers.infoBoxes.length, 1);
assert.equal((timers.totalBox as { text: string } | undefined)?.text, "1:00", "only the new attempt counts");

// Nylocas: pillars start it, the 31st lane wave is "Waves", the last nylocas gone "Cleanup", the boss "Boss".
timers.setRegion(TobRegion.NYLOCAS, "b");
assert.equal(timers.data.data.length, 0, "a new room clears");
tick = 1000; timers.onNpcSpawned(50, TOB_NYLOCAS_SUPPORT, undefined, 3, { x: 0, y: 0 }); timers.onGameTick(0);
for (let w = 0; w < 31; w++) {
    tick = 1004 + w * 4;
    timers.onNpcSpawned(100 + w * 2, 0, "Nylocas Hagios", 1, { x: 17, y: 24 });
    timers.onNpcSpawned(101 + w * 2, 0, "Nylocas Ischyros", 1, { x: 46, y: 25 });
    timers.onGameTick(1);
}
assert.equal(timers.data.findValue("Waves"), 124);
tick = 1200;
for (let i = 100; i < 162; i++) timers.onNpcDespawned(i, 0);
assert.equal(timers.data.findValue("Cleanup"), 200);
tick = 1216; timers.onNpcSpawned(70, NYLOCAS_BOSS_SPAWNING, "Nylocas Vasilias", 3, { x: 0, y: 0 });
assert.equal(timers.data.findValue("Boss"), 216);

// The same room in a new instance (a practice restart) starts over.
timers.setRegion(TobRegion.NYLOCAS, "c");
assert.equal(timers.data.data.length, 0);
// Sotetseg into its maze keeps the splits, even with a new instance base.
timers.setRegion(TobRegion.SOTETSEG, "d");
tick = 2000; timers.onGameTick(1);
assert.ok(timers.data.isException());
timers.setRegion(TobRegion.SOTETSEG_MAZE, "e");
timers.setRegion(TobRegion.SOTETSEG, "f");
assert.equal(timers.data.findValue("Starting Tick"), 2000);

console.log("tob qol room timers: ok");
