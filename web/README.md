# Web: the site, the launcher and the browser client

How players get onto the server (brief: `docs/team/web.md`). Nothing here runs per player on our
machines: the launcher and the browser client both run on the player's computer and join the same
game server, revision 242.

| Folder | What it is | State |
| --- | --- | --- |
| `site/` | The landing page with the two choices, and `server.json` | Ready; needs the host and key filled in |
| `launcher/` | The open-source launcher | Works: logs in to this server from RuneLite 1.13.7 |
| `client/` | The browser client (TSPS fork, revision 242 network layer, OpenScim's plugins) | Milestone 1: logs in over 242, walks the lobby, sees launcher players, bots and NPCs, chats, sends `::` commands |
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

It also puts the server's own RuneLite plugin, **ToB Practice** (`runelite-plugin/`), on RuneLite's classpath, where
it loads as a core plugin: it carries the features fed by this server's varps (Nylo Death Indicators so far).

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
  Windows (.msi), macOS (.dmg) and Linux (.deb, plus a portable .tar.gz for any distro) installers with a bundled Java runtime, and
  publishes a GitHub release `launcher-v<version>`. Then fill `launcher.url`/`sha256` in
  `server.json`.
- The macOS installer is unsigned for now; macOS asks the player to allow it in Privacy & Security.
  An Apple Developer ID costs $99 a year: the owner's call.

## The site

Static files in `site/`. Deploy: Settings → Pages → Source: GitHub Actions, then Actions →
"Web - deploy site" (manual). It refuses to deploy while `server.json` has no host or key.

## Browser client

The base is the TSPS client (BSD-2, `RSPSApp/tsps`, revision 241), pinned to a commit in
`client/upstream.json` and fetched at build time, with `client/` holding only our own files, laid
over it. Its 79 RuneLite-style plugins come along, and OpenScim's default plugins (MIT/Apache) are
added on top.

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
java web/relay/WsRelay.java origins=https://<site> [listen=127.0.0.1:43595] [game=127.0.0.1:43594] \
    [proxy=v1] [client-ip-header=CF-Connecting-IP]
```

- `origins=` is required: the pages allowed to connect (for local testing `http://localhost:3100`).
  The relay won't start without it, and refuses any other page with 403.
- A connection that hasn't finished its WebSocket handshake in 10 s is dropped.
- `proxy=v1` opens each game connection with a PROXY protocol v1 line carrying the player's
  address, so the game server's per-IP limit and logs see each player instead of the relay.
- `client-ip-header=` is for running behind a reverse proxy or tunnel: the header that carries the
  player's address (`CF-Connecting-IP` for Cloudflare, `X-Real-IP` for nginx). Set it only when
  nothing but that proxy can reach the relay; the value must be an IP address literal.

**Why `proxy=v1` matters:** rsprot lets 10 game connections in per IP address
(`DefaultInetAddressValidator`). Without it every browser player comes from 127.0.0.1, so the
eleventh is refused: measured, 12 logins through the relay, 10 in, then response 16. With
`proxy=v1` and the server change below, 12 logins from 12 addresses all got in, and 12 from one
address were still capped at 10, so the per-IP limit holds per player.

**The server side (the Admin):** the game server has to accept the PROXY line. In
`api/net/src/main/kotlin/org/rsmod/api/net/rsprot/NetworkFactory.kt`:

```kotlin
import org.jire.netty.haproxy.HAProxyMode
...
    override val haproxyMode: HAProxyMode = HAProxyMode.AUTO
```

AUTO takes connections with and without the line, so RuneLite players connecting directly are
unaffected (checked: a direct JS5 connection still answers 0), and rsprot only trusts the line from
loopback peers (its default `LOOPBACK_ONLY`), so nobody outside can claim another address. Turn on
`proxy=v1` at the relay only once the server has this.

For the Admin, once a host is chosen: run the relay beside the game server behind the site's TLS (a
reverse proxy path such as `/ws`, or a Cloudflare tunnel), and put its `wss://` address in
`server.json`'s `browser.websocket`.

### Settings import (`client/src/plugins`)

`import.js` reads a RuneLite profile export (`.properties`) and maps it onto the browser's plugins in
`registry.js`: enabled state and each setting by RuneLite's own config key, plus Ground Marker regions
and Inventory Tags. The 13 core RuneLite plugins there (Tile Indicators, Ground Markers, NPC
Indicators, Entity Hider, Camera, Anti Drag, Status Bars, Prayer, XP Drop, Skybox, Stretched Mode,
Interface Styles, Inventory Tags) are checked against RuneLite's source: group, key, type and
default. Plugin Hub ones keep browser defaults until their keys are checked. The upload page goes on
the site with the client, since the settings are kept in the client's origin.
`node --test web/client/test/import.test.mjs`.

### TSPS on the 242 protocol (`client/overlay`)

TSPS's scene, widgets, CS2 and plugins run unchanged; only its connection is replaced. Our files:

- `overlay/client/network/osrs242/`, laid over TSPS at `client/network/osrs242/`:
  - `Osrs242Session.ts`: TSPS's game socket. It opens the relay WebSocket, logs in with
    `src/net/login.js` (JS5 for the 23 archive CRCs first), answers TSPS's `hello` / `handshake`
    itself, reads the game stream and hands TSPS the messages its handlers already take.
  - `PlayerInfo242.ts` / `NpcInfo242.ts`: PLAYER_INFO and NPC_INFO_SMALL/LARGE_V6 decoded straight
    into TSPS's `PlayerSyncFrame` and `NpcInfoFrame` (bit codes and block order from RSProx's
    osrs-242 `PlayerInfoClient` / `NpcInfoClient`); `appearance.ts` rewrites the 242 appearance
    block in the layout TSPS's `AppearanceDecoder` reads.
  - `inbound.ts`: the other server packets in TSPS's message shapes: rebuilds (normal and
    instance), zone locs, interfaces (open top/sub, close, text, events, hide, position, colour,
    anim, heads, objects, models, angle, resync), clientscripts, varps, game messages,
    inventories (93 as TSPS's own inventory, every other one into its CS2 inventories),
    projectiles (`MAP_PROJANIM_V2`, `PROJANIM_SPECIFIC_V4`), spot anims on tiles (`MAP_ANIM`,
    `MAP_ANIM_SPECIFIC`), area and plain sounds (`SOUND_AREA`, `SYNTH_SOUND`), stats, run energy and weight, player ops, map flag, chat filters, hidden ops,
    interaction mode, server ticks.
  - `outbound.ts`: TSPS's own packets (its PacketWriter) read back and sent as 242 packets: walk,
    op player 1-8, op npc 1-5 and examine, op loc 1-5 and examine, op obj 1-5, if buttons (with
    CS2-created components sent as their parent, as the real client does), dialogue continue,
    close modal. Chat goes out as MESSAGE_PUBLIC (Huffman), `::` lines as CLIENT_CHEAT.
  - `Buf.ts`: byte and bit access with rsprot's Alt1-3 transforms.
- `overlay/tsps.patch`: the three seams in TSPS itself (8 lines): `init.ts` creates the session
  instead of a WebSocket, `send.ts` hands message objects to it, and `OsrsClient.applyNpcInfo`
  takes an already-decoded NPC frame.
  NPC transformations: `NpcInfo242` puts the new type on the update block (`transform`) and
  `OsrsClient.applyNpcTransform` re-types the NPC through `upsertNpcInstanceFromBinary` (with
  `NpcEcs.setSize` when the size changes), so Maiden's, Verzik's, Xarpus's and the nylocas' forms show.
  The ToB plugins are registered by one spread, `...TOB_PLUGINS`, in `CORE_PLUGINS`
  (`game/plugins/tobplugins/TobPlugins.ts`).
- `overlay/tsps6-npc-face-square.patch`: an NPC's face square carries the area's size, and the NPC
  faces that area's centre, as the real client does (TSPS offset it by the NPC's own size).
- `overlay/tsps7-npc-op-masks.patch` and `game/NpcOpMasks.ts`: NPC info's ops block hides an npc's options one by
  one (`hideAllOps` / `showAllOps` on the server); TSPS had only the whole-client hidenpcops switch.
- `overlay/tsps8-shift-walk.patch`: a plugin's own menu entry (Mark Tile, Tag, Mark object) is never the left
  click, as RuneLite's MenuAction.RUNELITE entries sort under Walk here (TSPS took the first non-walk entry, so
  Shift + left-click marked tiles). The Menu Entry Swapper gets a "Shift-click Walk here" preset.
- Facing targets: a player target is its index plus `PLAYER_INDEX_OFFSET` (0x10000), TSPS's own
  marker; anything else reads as an NPC index and the NPC faces nobody.
- `LOC_ANIM` names only the tile and shape, so `inbound.ts` finds the loc's id from the locs the
  server added there, else from the map's loc on that tile and shape.

`scripts/fetch-upstream.mjs` checks TSPS out at the pinned commit, applies `overlay/*.patch`, lays
the overlay over it and copies `src/` to `client/network/osrs242/lib`.

Tested on a local server built from main, through the relay:
- `capture242.mjs` + `replay242.ts`: a 60 s session, 3,307 packets, all decoded with no failure
  and no bytes left over (101 player infos, 101 NPC infos, 1,962 lobby locs).
- In headless Chrome: log in, walk (MOVE_GAMECLICK), public chat, the emote tab, a dialogue,
  `::party invite`; a scripted second player accepted and both got "has joined the party".
- With RuneLite 1.13.7 through the launcher: each client sees the other player standing beside
  it, and RuneLite gets the browser player's party invite.

Not translated yet (logged once each in the console as "not translated yet"): friends and ignore
lists, `HIDELOCOPS`, `VARP_RESET`, `WORLDENTITY_INFO_V7`, camera packets, `RESET_ANIMS`,
`MINIMAP_TOGGLE`, ground items, music, and clientscript array arguments (TSPS's
run_script takes none). These come with interfaces and combat effects.

The lobby's own interfaces work in the browser: the Gear stand's menu, the Supplies window with
its Runes / Gear / Ammo / Supplies tabs filled, and Take-1 putting the item in the inventory.

### Running the client

Needs Node 22 and the game server, the relay and the cache host running (below).

```
node web/client/scripts/fetch-upstream.mjs        # TSPS at the pinned commit + patch + overlay
(cd web/client/upstream/client && corepack enable && yarn install)
```

Put this in `web/client/upstream/client/.env.development.local` (not committed; the modulus is
the hex after `Modulus:` in the server's `.data/client.key`):

```
BROWSER=none
PORT=3100
GENERATE_SOURCEMAP=false
DISABLE_ESLINT_PLUGIN=true
REACT_APP_CACHE_BASE_URL=http://localhost:8090/
REACT_APP_DEFAULT_WS_URL=ws://127.0.0.1:43595
REACT_APP_DEFAULT_SERVER_ADDRESS=127.0.0.1:43595
REACT_APP_GAME_MODULUS=<modulus>
REACT_APP_BRAND_NAME=ToB Practice
REACT_APP_DEFAULT_SERVER_NAME=ToB Practice
```

```
node web/client/scripts/cache-host.mjs .data/cache/LIVE 8090
java web/relay/WsRelay.java listen=127.0.0.1:43595 game=127.0.0.1:43594 origins=http://localhost:3100
cd web/client/upstream/client && node ../scripts/run-with-env.mjs development ./node_modules/@craco/craco/dist/bin/craco.js start
# open http://localhost:3100/ , Existing User, then the username and password
```

The dev server needs about 1.8 GB of memory without source maps (3.2 GB with them). The first
visit downloads the cache (about 240 MB) and the browser keeps it after that.

### View distance

The browser's view distance defaults to the most TSPS allows, 160 tiles (TSPS's default was 25):
the client's own render distance, and the GPU plugin's Draw distance default when that plugin is
on. TSPS capped its plain renderer at 90 and only let 117 HD reach 160; the patch lifts that cap
(`render/render/draw2.ts`, `render/webgpu/frameConfig.ts`), so both draw 160. Players can lower
it in the GPU plugin. TSPS's performance profiles capped it at 12 tiles (low) and 20 (medium);
the patch makes every desktop profile 160, so every PC starts at 160 whatever Auto picks. Phones
keep 12: 160 tiles needs 49 map squares and the client holds at most 48 on a phone.

Checked in Lumbridge, plain renderer, High profile: 90 before, 160 after, with more countryside
drawn past the castle; frame rate the same (4.3 vs 4.4 fps on the sandbox's software GPU). The
sandbox browser, which Auto rates low, went from 12 tiles to 160.

### Building for the live site

```
node web/client/scripts/build.mjs --cache=<URL of the cache host> [--config=web/site/server.json] [--public-url=/play]
```

It fetches TSPS, applies the patch and overlay, installs, and builds static files into
`web/client/upstream/client/build` (23 MB), pointed at the server in `server.json`: the relay's
`browser.websocket`, `game.modulus`, and `name` as the client's name (page title, login screen,
client settings). It refuses to build while `browser.websocket` or `game.modulus` is empty or no
cache URL is given. TSPS's own branding ("RSPS.app") is replaced by that name (`overlay/client/config/brand.ts`).
The build needs about 4 GB of memory (`NODE_OPTIONS=--max-old-space-size=4096`).

Tested: built against a local `server.json`, served from a plain static server, logged in
through the relay with `proxy=v1` to a server with HAProxy AUTO, walked: 2,810 packets, 0 errors.

The cache is served by `scripts/cache-host.mjs` from the server's `.data/cache/LIVE`. A new
player downloads about 33 MB at startup and the rest (models, animations, sounds) as needed; the
browser keeps it, so returning players download nothing until the cache changes (Safari doesn't
keep the dat2). On the UK server it sits behind Cloudflare at `cache-uk.osrstob.com`, with a cache
rule making that host eligible for caching. The cache host sends `no-store` for `caches.json` and
`keys.json` and `public, max-age=0, s-maxage=86400` for the cache files, so Cloudflare keeps the
files for a day and the 200 Mbit/s server port isn't carrying every first-time download.

On a release that changes the cache, purge Cloudflare's copy of `cache-uk.osrstob.com` when the
server restarts (Caching → Configuration → Purge, or the API with a token limited to Cache Purge).
Otherwise players could get day-old files against a new `caches.json` and see broken models.

### The site's Play page

The "Web - deploy site" workflow builds the browser client into the site's `play/` folder when
`server.json` has both `browser.websocket` (the relay's `wss://` address) and `browser.cache`
(the cache host's address), using the Pages base path (`/tob_practice_mode/play` on github.io,
`/play` on a custom domain). The Browser panel's button checks for `play/` on load: there, it
reads "Play in browser" and links to it; missing, it stays "Coming soon". Empty browser fields
mean the site deploys as before, without `play/`.

For the Admin, once the owner's domain and tunnel are up:

1. `server.json`: `browser.websocket` = `wss://<relay hostname>`, `browser.cache` =
   `https://<cache hostname>` (plus `game.host` and `game.modulus` as before).
2. Relay: `origins=` is the site's origin (`https://degen19.github.io`, or the custom domain),
   and behind Cloudflare `client-ip-header=CF-Connecting-IP`, so the server sees each player's
   address and its limit of 10 applies per player.
3. Run "Web - deploy site".

Tested: built with `--out` into a copy of the site, served it: without `play/` the button reads
"Coming soon" with no link; with it, "Play in browser", which opened the client, logged in and
walked the lobby (3,177 packets, 0 errors).

### Found while testing (for the Admin and the lobby)

- **`::party` is the Party emote in the real client.** RuneLite's (and Jagex's) chat script runs
  an emote for any `::` line that starts with an emote's name, so `::party invite ...`,
  `::party accept ...` and the rest never reach the server from RuneLite: the player does the
  Party emote and sees "This emote can be unlocked by doing a birthday event." The browser client
  only claims the exact emote word, so its `::party ...` lines get through. Launcher players
  can't form a party until the command has another name (for example `::team`) or the party
  board is up. That's lobby code (`TobPartyScript.kt`), so I've left it.
- **Names with `_`:** the server refuses them with "That name is not usable. Remove odd symbols
  or try a simpler spelling." (login response 29, which carries those lines). The browser client
  now shows that message; the rule itself is the server's.
- **The OK login response's size byte** is a fixed 37 that the client ignores (rsprot's
  `GameLoginResponseHandler`); its fields are 34 bytes (`OkLoginResponseEncoder`), which
  `login.js` now spells out.

### Game size (the owner's requirement)

The client's settings (the client row at the top of the plugin list) have RuneLite's **Window
settings**: **Game size** (width x height) and **Resize type**. With **Keep game size** the game area
stays exactly at the game size however the browser window is resized or maximised, centred, with
the rest of the window as background (a window smaller than that shows as much as fits); with
**Keep window size** the game fills the window as before. They're stored per player under
RuneLite's own keys (`runelite.gameSize` as `WIDTHxHEIGHT`, `runelite.automaticResizeType` as
`KEEP_GAME_SIZE` / `KEEP_WINDOW_SIZE`, checked against RuneLite 1.13.7's `RuneLiteConfig` and
`ConfigManager`), so a RuneLite profile import (`CORE_SETTINGS` in `src/plugins/registry.js`)
carries them over as they are; a profile that has a game size but no resize type gets RuneLite's
default, Keep game size. The browser's own default is Keep window size, so nothing changes for a
player who never sets it. Code: `overlay/client/game/gamesize/`, plus the `dimension` config type,
the two settings and the viewport style in `tsps.patch`.

Tested in headless Chrome: 1000x650 with Keep game size gave a 1000x650 game area in a 1280x800
window and still 1000x650 after resizing it to 1600x1000; switching to Keep window size while
logged in made it 1574x1000 (the window less the sidebar strip) at once.

### TSPS of 23 December (`upstream.json`)

- Moved from 28 November's commit to 23 December's. All our upstream edits are one patch now, `overlay/tsps.patch`
  (the eight of before, less what TSPS took in itself: the click cross, the entity hider's hook). After editing a
  TSPS checkout, remake it with `git diff <commit> -- client`, leaving out the overlay's own files.
- TSPS ships most plugins as signed packages it downloads from its GitHub. The page never does that here: `build.mjs`
  puts one pinned release (`upstream.json`, `plugins`) under `hub/`, and the client checks its signature and hashes
  as TSPS does. Updating them is a new commit there and a site deploy. `hub.ts` says which start installed and on.
- The Menu Entry Swapper's Shift-click Walk here preset went with TSPS's old copy of that plugin. Shift + left-click
  still walks past a plugin's own entries (`MenuEngine.ts`).

### Phones (`osrs242/MobileFrame.ts`)

The server only knows the desktop gameframes. On a phone the session shows `toplevel_osm` (601) and `orbs_osm` (897)
in their place and renames components both ways, by their names in the cache, so neither the server nor the launcher
changes. Touch controls, the portrait layout and the chat keyboard are TSPS's.

Tested in headless Chrome as a Pixel 7 and an iPhone 14 against a local server: login, the lobby, the orbs (run,
prayer, world map reach the server as 160:28, 160:20, 160:55), portrait, and into Sotetseg's room by tapping him, up
to the barrier's question. Not tried on a real phone.

### The cache in pieces (`scripts/cache-host.mjs`)

Cloudflare fetches a whole file before it answers a first range of it: 12 to 17 s for the 264 MB dat2, for the first
players after each release. The cache host now also serves `main_file_cache.dat2/<start>-<end>` as a file of its own,
and names the cache `spans-<time>` so the client asks for those (`HttpRange.ts`), six at a time. Ranges still work, for
older clients and hosts. A new build has a new name, so there is nothing to purge in Cloudflare after a release.

### Next

1. The party board in the browser, once the lobby's board is in (the owner, 28 Nov: any player
   creates a party at the board, others apply there, the leader accepts).
2. Interfaces: the packets listed under "Not translated yet", ground items.
3. Combat effects, then the ToB rooms.

Before it goes public: the server side of the PROXY protocol (the Admin, above).
