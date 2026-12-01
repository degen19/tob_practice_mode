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
- Ground Markers marks a tile on shift + left-click. It must be shift + right-click only, as in RuneLite: shift-click
  is how Menu Entry Swapper players force Walk here.
- The UK cache host serves a defragmented copy (`web/client/scripts/defrag-cache.mjs`): the sparse loader's range
  spans assume each group is contiguous, and an incrementally built cache isn't ("Sector index id mismatch").
- Launcher 1.0.1: RuneLite 1.13's saved Jagex logins (`SessionStore`) read as empty and are never written, so the
  login screen asks for this server's username and password instead of offering the player's real account.
