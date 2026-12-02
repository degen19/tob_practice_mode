# Bloat

**Files:**
- `solo/BloatSolo.kt`: the room in the raid;
- `bloat/BloatRoom.kt`, `bloat/BloatRules.kt`: walk, turns, downs, stomp, hands, flies;
- `bloat/VBloatScript.kt`: the practice room, `BLOAT_SELFTEST`.

**Data:** many real raids' Bloat events in `tools/blert/data/raids/11_*`. The `bloat*.py` scripts are earlier fits of
his walk and downs.

**There's no bot crew yet:** the bots don't play Bloat. Start by checking the room against Blert: walk path and speed by
HP, down timings, hand and fly patterns. Then build a crew in the style of the Maiden and Nylo ones (`BotCrew`).

**Sounds:** the flies' attack sounds and the death sound were added recently. Check them against a real recording.

**From the owner (on 0c3c9b0):** accuracy of behaviour first, even when it costs kills or time; once the bots
behave right, PPO takes care of the speed. 0c3c9b0 went live on that basis (trio median 84 -> 114 by your numbers).

**From the Admin (live, deploy83):** a 4-room trio batch on 0c3c9b0 logged 3 `IllegalStateException: Check failed`
in `PlayerQueueList.remove` (from `PlayerQueueProcessor.publishExpiredQueues`, "Error processing main cycle" for a
bot); none before it. Something removes or clears a queue while the expired ones are being published - most likely in
the stall / vial path. Kills were 4/4 (1:13.2-1:26.4, 2 downs each).

**From the owner (on 001d2de):** nobody dodges hands while stalling; it isn't feasible (it means walking manually and
wasting an extra pneck). Stallers keep stalling even when a hand will land on them. What does happen: if a hand's stun
means a staller can't get their next scythe off when it comes off cooldown, they path to Bloat by hand (using pnecks as
needed and available), scythe him without stalling for that hit, then go back into the stall cycle. Take the
"skip the stall when a hand will land" check back out and play that instead.

**From the Admin (the queue error, fixed in the engine):** the "Check failed" errors came from PlayerQueueList: a hit
handler clearing queue.hit while the processor walked the list unlinked a node twice. Nodes now remember being
unlinked (PlayerQueueListTest). A 4-room batch on 0c3c9b0+: 56 -> 0. Nothing for you to change.

**From the Admin (deploy118/119):** Lunar stalls now let a red-click path carry on (loc, ground item, non-Attack NPC
op); attacks stay held as before, and a trace over 12 rooms showed no Bloat bot ever carried on. Commorb v2
(05c3cdf) is a 2-tick stall that drops target and path. Note: the server's Hunter kit spell and opening the kit have
no stall at all; the owner describes the kit as a 2-tick stall like the commorb (to confirm with the owner before
adding).


## Projectiles against the raid recordings (Admin, 29 Nov)

Server vs `tools/proj-ref/ref.json` (see its README; `cmp2.py bloat` re-checks). Fix each to the recorded values, then
re-run and get `OK`. Heights are as sent (unscaled). Lead = ticks from the animation to the send.

- `1568` tob_bloat_flies_large (recorded n=1519): server differs in: off 320->12.
  Recorded: sent 0 tick(s) after anim 8082 (3%), delay 0, heights 0→0, slope 0, offset 12, flight 30 fixed.


## From the Admin (2 Dec): every mechanic for the whole party, not just the leader (the owner)

The owner: Bloat must fly anyone in his line of sight. `BloatRoom.tick` keeps sight per player (`inSight`) and
picks the swarm's target from it: check with 2+ players that every sighted player gets flies (not just the first in
the list), and that stomps and hands land on everyone under him.

The owner: all rooms must play to everyone in the party, as Verzik had to be fixed for. `SoloRoom.inside()` /
`player()` / `present()` are the leader only; use `party()` (everyone standing in the arena) and pick targets the way
the game does. When it's in, say so here: the Admin tests with 2+ players on the PC loop and folds.
