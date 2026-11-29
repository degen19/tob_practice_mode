# tob-recorder raid data (private: never merge into main or publish)

From the owner's friend, 29 Nov 2026: 303 recordings from his ToB-recorder plugin (`tob-recorder_2026-11-29.zip`, 51 MB,
878 MB unzipped, JSON lines). Files are named by the first room; most hold a whole raid: Maiden 283, Bloat 83,
Nylocas 49, Sotetseg 24 (maze 9), Xarpus 14, Verzik 14.

## His terms (the owner relayed them)
- **Mechanics only.** Use it to validate the game's own behaviour: NPC movement and pathing (Nylocas first),
  projectiles, NPC attacks, animation/spot-anim/sound timings.
- **Not a model for play.** Don't copy, fit or train the bots on his gameplay - some of his raids have unusual
  play in them. Bot behaviour keeps coming from Blert's top teams.
- It holds other players' names and chat: keep it on this branch, out of main and out of anything public.

## Format (format 1)
- `start`: world, self, room, tob varbits, inventory, equipment.
- `scene` (on every map change): instance base, plane, regions/templateRegions, chunks, collision.
- `tick`: `t` (client tick), `st`, `cyc` (client cycle), `ms`, `ev` (events), `npcs`, `players` (name, index,
  pos/wpos, orientation, pose anim, equipment), `self`.
  - events (`e`): varbit, varp, interact, anim, spotanim, gfx, projectile, area_sound, sound, obj_spawn/despawn,
    npc_spawn/despawn/change/info, stat, inventory, equipment, click (his own inputs: walk/attack/cast), chat,
    widget_open/close; each with the client cycle it happened on.
- `stop`: reason, ticks.

Fetch: `git fetch origin data/tob-recorder && git show FETCH_HEAD:tob-recorder_2026-11-29.zip > raids.zip`,
then unzip it outside the repo.
