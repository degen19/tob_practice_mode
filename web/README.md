# Web: the site, the launcher and the browser client

How players get onto the server (brief: `docs/team/web.md`). Nothing here runs per player on our
machines: the launcher and the browser client both run on the player's computer and join the same
game server, revision 242.

| Folder | What it is | State |
| --- | --- | --- |
| `site/` | The landing page with the two choices, and `server.json` | Ready; needs the host and key filled in |
| `launcher/` | The open-source launcher | Works: logs in to this server from RuneLite 1.13.7 |
| `client/` | The browser client (TSPS fork, revision 242 network layer, OpenScim's plugins) | Not started: see "Browser client" |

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

Not started yet. The plan:

- Base: the TSPS client (BSD-2, `RSPSApp/tsps`, revision 241), pinned to a commit and fetched at
  build time; `client/` holds only our own files, laid over it. Its 79 RuneLite-style plugins
  come along, and OpenScim's default plugins (MIT/Apache) are added on top.
- Network: TSPS speaks its own WebSocket protocol. We replace that layer with the real revision 242
  game protocol, so the browser and launcher players are on the same protocol and server. The
  milestones are: login and the server's cache; players and NPCs; interfaces; combat effects; the ToB
  instances.
- What the server side needs (the Admin, once a host is chosen): a secure WebSocket endpoint that
  passes bytes through to port 43594 (for example `websockify`, behind Cloudflare), and the
  server's cache files served over HTTPS for the client's cache loader.
