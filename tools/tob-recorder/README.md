# ToB Recorder (full)

A read-only RuneLite plugin. It records everything the client can see in a Theatre of Blood
raid, one JSON line per game tick, to `~/.runelite/tob-recorder/`. It records while you
play and while you spectate (spectated ticks carry `"spec": true`).

Build: `../../gradlew -p tools/tob-recorder jar`. Recordings on our servers (the ToB Practice launcher) go to
`~/.runelite/tob-recorder/practice-server/`, named `practice_*`, apart from real-game ones. Then copy the jar into
`~/.runelite/sideloaded-plugins/` and start RuneLite with `--developer-mode`.

## Lines

| `type` | When | Holds |
|---|---|---|
| `start` / `stop` | start and end of a file | world, ToB varbits snapshot; stop reason |
| `scene` | map load | template region, collision flags, objects |
| `party` | party changes | `names` (from the party HUD), `tobState` (varbit 6440) |
| `tick` | every game tick | see below |

## Tick fields

- Timing: `t` (client tick), `st` (server tick, varp 3079), `cyc` (client cycle), `ms` (wall clock), `fps`.
- `npcs[]` and `players[]`:
  - `pos` (template tile), `draw` (where the model is drawn, fractional tiles), `ori`
  - `anim` + `af` (frame), `pose` + `pf`
  - `hp` [ratio, scale], `tgt`, `spot`, `dead`
  - npc `oh` (overhead icons); player `pray` and `eq` (only when it changes)
- `self`:
  - `hp`, `prayer`, `spec`, `energy`, `run`
  - `dest` (clicked destination), `prayers`, `boosted` stats
  - `cam` [yaw, pitch, zoom]
- `ev[]`: the events between this tick and the last, in arrival order. Each has `n` (order) and `cyc`.
  - Actors: `npc_info`, `npc_spawn`/`npc_despawn`/`npc_change`, `player_spawn`/`player_despawn`, `anim`, `spotanim`, `gfx` (graphics objects), `projectile`
  - Hits: `hitsplat` (with `gone` fade cycle, `mine`/`others`), `death`
  - State: `interact`, `overhead_text`, `varbit`/`varp`, `stat`, `inventory`, `equipment`
  - Audio and chat: `sound`/`area_sound`, `chat` (public and game only)
  - Input and UI: `click` (with wall-clock `ms`), `widget_open`/`widget_close`
  - World: `collision` (changed tiles), `item_spawn`/`item_despawn`, object spawns and despawns, `gamestate`, `marker` (your hotkey)

Stalls show up as a `click` whose expected step or attack lands one or more ticks late
in `pos`/`anim`. Comparing `ms` on the click with the tick `ms` shows where in the tick
it was sent.

## In the ToB Practice launcher

Launcher 1.0.8+ loads any jar in `~/.tobpractice/local-plugins/` as a core plugin. Nothing ships there; it's for
your own machine. To run the recorder on our servers, build it with its package moved to
`net.runelite.client.plugins.tobrecorder` (core plugins are found by package) and drop the jar in that folder.
