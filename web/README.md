# Web: the site, the launcher and the browser client

How players get onto the server (brief: `docs/team/web.md`). Nothing here runs per player on our
machines: the launcher and the browser client both run on the player's computer and join the same
game server, revision 242.

| Folder | What it is | State |
| --- | --- | --- |
| `site/` | The landing page with the two choices, and `server.json` | Ready; needs the host and key filled in |
| `launcher/` | The open-source launcher | Works: logs in to this server from RuneLite 1.13.7 |
| `client/` | The browser client (TSPS fork, revision 242 network layer, OpenScim's plugins) | TSPS base runs on the server's cache up to the login screen; logging in over 242 is next |
| `relay/` | WebSocket to game-port relay for the browser client | Works locally |

## server.json

`site/server.json` is the one place both clients learn where the server is. The Admin fills in:

- `game.host`: the server's public host name (the domain, once bought).
- `game.modulus`: the hex after `Modulus:` in the server's `.data/client.key`.
- `game.world`: the `world` from `game.yml` (255 by default).
- `launcher.url` / `launcher.sha256`: the `tob-launcher.jar` of the latest launcher release and its
  line in that release's `SHA256SUMS`. Installed launchers update themselves to this version.

The client always connects to port 43594.

## The launcher

A small Java app (`launcher/`). On each start it:

1. reads `server.json` from the site (or `--config=<file or URL>`);
2. updates itself if `launcher.version` is newer;
3. downloads the RuneLite release pinned in `server.json` (`runelite.bootstrap`, checked against
   `bootstrapSha256`), checking every jar against the bootstrap's hashes;
4. checks the RuneLite jars still have every patch point (below), and refuses to start if not;
5. starts RuneLite with the player's own `.runelite` profile, plugins and settings, with itself as
   a Java agent that patches three things in memory as classes load:
   - RuneLite's jav_config host check (the agent serves the jav_config on 127.0.0.1);
   - the client's game host check (the methods that fail with `invalidhost`) to this server's host;
   - the RSA modulus, to this server's.

Patch points are found by what the code does, never by obfuscated names (`Patches.java`).

The served jav_config sets `param=30=true`. That keeps the username and password login: after
Existing User the client shows Jagex's "The move is almost here" notice, and its Login button opens
the username and password box (the notice is the client's own and can't be hidden). It also
serves a one-world list, so the world switcher only offers this server, and keeps this server's
cache in its own folder (`cachedir=tobpractice`), apart from the player's normal OSRS cache.

### A new server revision

Find the RuneLite bootstrap commit for the revision
(`git log -- bootstrap.json` on the `gh-pages` branch of `runelite/static.runelite.net`; RSProx's
`getBootstrapCommitHash` lists past ones). Put its raw URL and SHA-256 in `server.json`, then run

```
cd web/launcher && ../../gradlew test jar
java -jar build/libs/tob-launcher.jar --headless --verify --config=../site/server.json
```

It must print "Patch check passed".

### Building and releasing

- Build and test: `cd web/launcher && ../../gradlew test jar` (Java 21; the jar targets 17).
- Release: Actions → "Web - launcher release" (manual), with the version. It builds the jar, the
  Windows (.msi), macOS (.dmg) and Linux (.deb) installers with a bundled Java runtime, and
  publishes a GitHub release `launcher-v<version>`. Then fill `launcher.url`/`sha256` in
  `server.json`.
- The macOS installer is unsigned for now; macOS asks the player to allow it in Privacy & Security.
  An Apple Developer ID costs $99 a year: the owner's call.

## The site

Static files in `site/`. Deploy: Settings → Pages → Source: GitHub Actions, then Actions →
"Web - deploy site" (manual). It refuses to deploy while `server.json` has no host or key.

## Browser client

The base is still to come: the TSPS client (BSD-2, `RSPSApp/tsps`, revision 241), pinned to a commit
and fetched at build time, with `client/` holding only our own files, laid over it. Its 79
RuneLite-style plugins come along, and OpenScim's default plugins (MIT/Apache) are added on top.

### Network layer (done: `client/src/net`, `client/src/crypto`, `client/src/cache`)

The real revision 242 protocol, in plain ES modules that run in the browser and in Node. It replaces
TSPS's own WebSocket protocol, so the browser and launcher players share one protocol and one server.

- **JS5:** the cache comes from the game server's own JS5 service, as RuneLite's does, so the cache
  needs no separate HTTPS hosting. The master index and all 25 reference tables (122,841 groups) load
  in about 0.5 s on a local server.
- **Login:** the 242 login block (RSA with the server's key, XTEA, the 23 archive CRCs in the desktop
  client's order and byte orders), the SHA-256 proof of work, and the OK response (its size byte says
  37; 34 bytes follow).
- **Game stream:** ISAAC both ways, 1- and 2-byte opcodes, the 152 server packets' sizes (from
  rsprot's osrs-242), and a `NO_TIMEOUT` keepalive (without it the server drops the session after
  about 20 s).

Tested on a local server through the relay: a 60 s session decoded 3,704 packets with no error,
including 101 player updates (one a tick). A launcher player (RuneLite 1.13.7) saw the browser
player standing beside him in the lobby and could right-click "Trade with browserpal3".

```
node web/client/test/live/js5-live.mjs ws://127.0.0.1:43595 242
node web/client/test/live/login-live.mjs ws://127.0.0.1:43595 242 <modulus> <user> <password> 60
```

### The relay (`relay/WsRelay.java`)

A browser can't open a TCP socket, so `WsRelay` takes a WebSocket and passes its bytes to port 43594
unchanged. One Java file, JDK only:

```
java web/relay/WsRelay.java listen=127.0.0.1:43595 game=127.0.0.1:43594 origins=https://<site>
```

For the Admin, once a host is chosen: run it beside the game server behind the site's TLS (a reverse
proxy path such as `/ws`, or Cloudflare), and put its `wss://` address in `server.json`'s
`browser.websocket`. Every browser player then reaches the server from 127.0.0.1, so per-IP login
limits and logs see one address for all of them; if that matters, the relay needs to pass the PROXY
protocol on (rsprot has a `haproxy` module).

### Settings import (`client/src/plugins`)

`import.js` reads a RuneLite profile export (`.properties`) and maps it onto the browser's plugins in
`registry.js`: enabled state and each setting by RuneLite's own config key, plus Ground Marker regions
and Inventory Tags. The 13 core RuneLite plugins there (Tile Indicators, Ground Markers, NPC
Indicators, Entity Hider, Camera, Anti Drag, Status Bars, Prayer, XP Drop, Skybox, Stretched Mode,
Interface Styles, Inventory Tags) are checked against RuneLite's source: group, key, type and
default. Plugin Hub ones keep browser defaults until their keys are checked. The upload page goes on
the site with the client, since the settings are kept in the client's origin.
`node --test web/client/test/import.test.mjs`.

### Running the client (TSPS base)

```
node web/client/scripts/fetch-upstream.mjs        # TSPS at the commit in upstream.json, plus overlay/
(cd web/client/upstream/client && corepack enable && yarn install)
node web/client/scripts/cache-host.mjs .data/cache/LIVE 8090
cd web/client/upstream/client && BROWSER=none PORT=3100 REACT_APP_CACHE_BASE_URL=http://localhost:8090/ \
  node ../scripts/run-with-env.mjs development ./node_modules/@craco/craco/dist/bin/craco.js start
# open http://localhost:3100/play
```

`cache-host.mjs` serves the game server's own cache (the `.dat2`/`.idx` files in `.data/cache/LIVE`) in
the layout the TSPS loader reads, with HTTP ranges, so the client always runs on exactly the server's
cache. Status: the client loads it (about 240 MB on a first visit, kept by the browser after that) and
reaches the login screen. Login and play over the revision 242 protocol are next (`overlay/`).

### Requirements from the owner

- **Game size, as in RuneLite.** Window settings with a game size (width x height) and a resize type,
  like RuneLite's "Game size" and "Resize type: Keep game size". With "Keep game size", resizing or
  maximising the browser window leaves the game area exactly the size the player set; the extra space
  is just background. The setting is kept per player, and the RuneLite profile import carries it over
  (RuneLite's own config keys; check them against RuneLite's source, as the other imports were). TSPS
  has a stretched mode but nothing like this, so it's new work.

### Next

Lay the network layer into TSPS (`overlay/`). The seam, from reading TSPS at the pinned commit:

- Inbound: TSPS decodes its own packets (`network/packet/ServerBinaryDecoder.ts`) into plain message
  objects and hands each to `processServerMessage` (`network/serverConnection/handlers/dispatch.ts`).
  An `Osrs242Session` in the overlay decodes the real 242 packets (`client/src/net`) and calls
  `processServerMessage` with the same shapes, so TSPS's handlers, scene and widgets stay as they are.
  Player and NPC info are the exception: decode 242 PLAYER_INFO / NPC_INFO straight into TSPS's
  `PlayerSyncFrame` (`game/sync/PlayerSyncTypes.ts`) and its NPC equivalent, not into TSPS's own
  bit format. RSProx's `protocol` module (osrs-242 decoders, MIT) is the reference for every payload.
- Outbound: TSPS sends through `network/serverConnection/connection/send.ts`; the overlay routes those
  calls to 242 client packets (walk, op npc/loc/player, if button, chat, ...).
- Connection: `connection/init.ts` opens the relay WebSocket and runs the 242 login from
  `client/src/net/login.js` instead of TSPS's handshake.

Milestone 1 (the owner tries it on his PC): log in, walk the lobby, see launcher players and NPCs,
form a party. Then interfaces, combat effects, the ToB instances, and the owner's game size setting.
Before it goes public: the per-IP cap (PROXY protocol through the relay), relay hardening, the login
response length and the underscore rejection.
