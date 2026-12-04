import assert from "node:assert/strict";
import { RoomData, formatDiff, formatTime, infoboxText, isChat, isInfobox, isLiveOverlay, item } from "./roomData";

assert.equal(formatTime(0), "0:00.0");
assert.equal(formatTime(1), "0:00.6");
assert.equal(formatTime(2), "0:01.2");
assert.equal(formatTime(100), "1:00.0");
assert.equal(formatTime(299), "2:59.4");
assert.equal(formatTime(167), "1:40.2");
assert.equal(formatDiff(10, 5), " (0:03.0)");
assert.equal(infoboxText("1:40.2"), "1:40");

assert.ok(isChat("ALL") && isInfobox("ALL") && isLiveOverlay("ALL"));
assert.ok(isLiveOverlay("LIVE_OVERLAY_AND_CHAT") && isChat("LIVE_OVERLAY_AND_CHAT") && !isInfobox("LIVE_OVERLAY_AND_CHAT"));
assert.ok(!isChat("OFF") && !isInfobox("OFF") && !isLiveOverlay("OFF"));

const d = new RoomData();
assert.deepEqual(d.lines(false), [{ left: "Room", right: "0:00.0" }]);
assert.ok(d.start(1000));
assert.ok(!d.start(1005));
d.add(item("Room", d.getTime(1000), { sort: 99, compareName: "30s" }));
d.add(item("70s", d.getTime(1030), { sort: 1 }));
d.add(item("50s", d.getTime(1060), { sort: 2, compareName: "70s" }));
d.updateTotalTime(1070);
assert.deepEqual(d.lines(false).map((l) => l.left), ["70s", "50s", "Room"]);
assert.deepEqual(d.lines(true)[1], { left: "50s", right: "0:36.0 (0:18.0)" });
d.updateHiddenItems(true);
assert.deepEqual(d.lines(false).map((l) => l.left), ["Room"]);

const e = new RoomData();
e.start(50, true);
e.updateTotalTime(60);
assert.deepEqual(e.lines(true), [{ left: "Room", right: "0:06.0*" }]);
e.addRoomTimeToTotal();
assert.equal(e.totalTime, 10);

console.log("tob qol room data: ok");
