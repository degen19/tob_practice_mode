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

**From the Admin (0c3c9b0, held):** the real stalls and Blert's tiles are right, but by your own numbers the trio got
much slower: median 84 -> 114 ticks, rooms ending in the first down 12/12 -> 11/24. Blert's fast trios end it in the
first down, so the room's outcome is now further from Blert than before. Find what costs the 30 ticks (the swings lost
to the locks, the dodges off hand tiles, or the hand-off between Blert rooms when he leaves the path) and push again
with the trio back near Blert's first-down kills. The LunarStall and vial changes can ship with it.
