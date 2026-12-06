# Web: the site, the launcher and the browser client

How players get onto the server. Two choices on one site, both joining the same game server, so browser and launcher
players group together. Nothing runs on the host per player beyond the game server itself.

## What to build

1. **The site:** a landing page with the two choices, a short what-it-is, and links. Notes, worded as the owner gave
   them:
   - **Play with Launcher:** "Play with your native RuneLite plugin settings through an open-source launcher", with a
     link to the launcher's source.
   - **Play in your browser:** "Uses plugins only available in the browser, which may not mimic RuneLite 1:1".
2. **The launcher:** small, open source, installs once and updates itself. It opens the player's own RuneLite pointed at
   this server (the way RSProx does on the owner's PC), so their RuneLite profile and plugin settings are used as they
   are.
3. **The browser client:** an OSRS web client for this revision (240.2) that connects to the same server (same protocol,
   same cache), with OpenScim's default plugin set built in. Look at what OpenScim ships and match it first; ToB plugins
   (Nylo labels, tick counters, Maiden / Verzik / Sotetseg helpers) after.
4. **Settings import:** a RuneLite profile export (`.properties`) uploaded on the site carries over to the browser
   client's matching plugins where it can.

## Rules

- No streamed RuneLite: it costs the host per player-hour (the owner's call).
- Branch `room/web`. Anything that touches the game server (login, the world list, the protocol) goes through the Admin.
- Hosting choices that cost money go to the owner before they're made.
- Players have no bot access on the live server for now (see `lobby.md`); the owner keeps a test server with bots.

## From the Admin (1 Dec, launch night)

- Play in browser is hidden for launch (the owner's call): `server.json`'s `browser` fields are empty, so the site
  deploy builds no `play/`. Put them back (`wss://play-uk.osrstob.com`, `https://cache-uk.osrstob.com`) when the
  client is ready. The owner found it slow and buggy in the lobby (videos in the Admin's chat, 1 Dec 01:40-01:48).
- Ground Markers marked a tile on shift + left-click. Fixed (1 Dec): its options now sit below Walk here, so
  shift + left-click walks (Menu Entry Swapper's forced walk) and the options are only in the shift + right-click menu.
- Live builds drop `console.log`/`console.debug` (craco's Terser `pure_funcs`): the scene code logged every loc and
  chunk, about 12,000 lines from login to the lobby, and the browser keeps each logged object alive for DevTools.
- `UPDATE_REBOOT_TIMER_V2` is translated (1 Dec): browser players see "System update in: m:ss" during the UK release
  countdown, as the launcher's players do.
- Local test stack (Admin, 1 Dec): login to lobby in about 11 s, Maiden's room loads in about 3 s. Still to do: the
  client asks the relay's host for `/api/world-info`, `/api/login-screen`, `/api/item-prices` and
  `/api/item-alchemy` (TSPS server endpoints our relay doesn't have; harmless but noisy), and these packets aren't
  translated yet: the friend and ignore lists, `WORLDENTITY_INFO_V7` (boats; empty here).
- Game packets the browser dropped (Admin, 5 Dec): `CAM_SHAKE`, `CAM_TARGET_V4` (spectating), `CAM_RESET`,
  `HINT_ARROW`, `MINIMAP_TOGGLE`, `RESET_ANIMS`, `HIDELOCOPS` and `VARP_RESET` now translate (`inbound.ts`); the ones
  TSPS had no handler for live in `overlay/tsps2-game-packets.patch` (applied after `tsps.patch`) and
  `overlay/client/game/LocOpsVisibility.ts`. The owner's bar: plugins may differ from RuneLite, the game may not.
- Items (Admin, 5 Dec): TSPS sends inventory ops, drags, use-on and ground-item ops as its own messages; the session
  turns them into `IF_BUTTONX` (the obj's op by name, op2-4/6/7 as `HeldOpScript` reads them), `IF_BUTTOND`,
  `IF_BUTTONT`, `OPNPCT`, `OPPLAYERT`, `OPLOCT` (V2), `OPOBJT` and `OPOBJn` (layouts from rsprot's 242 decoders).
  Ground items come from `OBJ_ADD` / `OBJ_COUNT` / `OBJ_DEL` as TSPS's `ground_items` deltas; `OBJ_ADD` is 14 bytes in
  242 (it was skipped as 17, which garbled the rest of that zone packet). Anti Drag (RuneLite's, 30 client ticks,
  always on) is `tobantidrag` with `overlay/tsps3-antidrag.patch`.
- The UK cache host serves a defragmented copy (`web/client/scripts/defrag-cache.mjs`): the sparse loader's range
  spans assume each group is contiguous, and an incrementally built cache isn't ("Sector index id mismatch").
- Launcher 1.0.1: RuneLite 1.13's saved Jagex logins (`SessionStore`) read as empty and are never written, so the
  login screen asks for this server's username and password instead of offering the player's real account.

## RuneLite shield (launcher 1.0.6+)

The launched client sends nothing to RuneLite or the wiki's crowdsourcing:

- `RuneLiteServices` rewrites `runelite.properties` at the front of the classpath:
  - `runelite.api.base` and `runelite.session` go to the agent's loopback stub (`/runelite-stub`).
  - `runelite.ws` (party) goes to our own party hub (`server.json` `runelite.party`, served by `web/relay/WsRelay.java` on `/ws2`).
- `NetworkShield` (the agent, in the client JVM) sends any connection to `api.runelite.net`, `runelite.net` or `crowdsource.runescape.wiki` to a closed loopback port. This catches the hardcoded crowdsourcing upload.
- Item prices: the stub answers `item/prices.js` from the wiki's real-time prices (`prices.runescape.wiki`), cached for 30 minutes.
- Still allowed:
  - `static.runelite.net` and `repo.runelite.net` (bootstrap, client config, Plugin Hub downloads).
  - Jagex hiscores and the wiki's own lookups.
  - Plugin Hub plugins, which can reach whatever they like.
