import assert from "node:assert/strict";
import { MobileFrame } from "./MobileFrame";

const uid = (group: number, child: number) => (group << 16) | child;
const phone = new MobileFrame(true);
assert.equal(phone.inbound({ action: "set_root", groupId: 161 }).groupId, 601);
assert.deepEqual(phone.inbound({ action: "open_sub", targetUid: uid(161, 33), groupId: 160, type: 1 }),
    { action: "open_sub", targetUid: uid(161, 33), groupId: 897, type: 1 }, "the orbs open as the mobile ones");
assert.equal(phone.inbound({ action: "set_flags_range", uid: uid(161, 62) }).uid, uid(601, 97), "stone3");
assert.equal(phone.inbound({ action: "set_text", uid: uid(149, 0) }).uid, uid(149, 0), "other interfaces are left alone");
assert.equal(phone.toServer(uid(897, 24)), uid(160, 28), "the run orb");
assert.equal(phone.toServer(uid(601, 97)), uid(161, 62));
assert.equal(phone.toServer(uid(541, 9)), uid(541, 9));

phone.inbound({ action: "set_root", groupId: 164 });
const target = phone.inbound({ action: "open_sub", targetUid: uid(164, 33), groupId: 149, type: 1 }).targetUid;
assert.equal(target >>> 16, 161, "a classic frame's mounts are named by the 161 component TSPS keeps");

const desktop = new MobileFrame(false);
assert.equal(desktop.inbound({ action: "set_root", groupId: 161 }).groupId, 161);
assert.equal(desktop.toServer(uid(160, 28)), uid(160, 28));
assert.equal(desktop.setActive(true), 601);
assert.equal(desktop.setActive(true), undefined);
assert.equal(desktop.setActive(false), 161);
console.log("mobile frame tests passed");
