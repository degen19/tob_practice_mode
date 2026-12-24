# The UK world (uk.osrstob.com)

Contabo Cloud VPS 10, Portsmouth: 81.0.247.178, Ubuntu 24.04, 4 vCPU / 8 GB / 100 GB, daily Auto Backup.
Root login with the owner's SSH key.

| Container | What it is | Reached at |
| --- | --- | --- |
| `game` | The game server (the public build: no bot code), with the browser relay running beside it | `uk.osrstob.com:43594` (launcher), relay on `relay:43595` inside |
| `cache` | `web/client/scripts/cache-host.mjs` serving the image's own cache | `cache:8090` inside |
| `party` | Parties of the browser-only version (`web/solo/party-relay.mjs`): passes players' clicks on, runs no game | `party:8787` inside, reached through the browser relay under `/solo` |
| `tunnel` | `cloudflared`, tunnel `tob-uk` | `play-uk.osrstob.com` -> `http://relay:43595`, `cache-uk.osrstob.com` -> `http://cache:8090` |

The relay runs in the game's container because the server trusts a PROXY line (each browser player's address) only
from loopback. Only 43594 and SSH are open on the server; the relay and the cache host are only reached through the
tunnel.

What outlives a rebuild is in the `tob-uk_state` volume: the RSA keys (so the modulus in `server.json` stays good),
the database (accounts) and the room recordings. The world's `game.yml` is `world.yml` here.

## First time

```
ssh root@81.0.247.178
git clone https://github.com/degen19/tob_practice_mode.git /opt/tob/dev
bash /opt/tob/dev/deploy/uk/setup.sh
nano /opt/tob/.env        # TUNNEL_TOKEN= the token from Zero Trust -> Networks -> Tunnels -> tob-uk -> Overview
bash /opt/tob/dev/deploy/uk/release.sh
```

`setup.sh` installs Docker (Ubuntu's own packages), adds a 4 GB swap file, opens SSH and 43594 in ufw and copies
`env.example` to `/opt/tob/.env` (mode 600). The first `release.sh` takes about half an hour (it builds the cache
from OpenRS2 and the whole server); later ones reuse Gradle's cache. It ends with the line
`Modulus for server.json: ...`.

## A release

```
ssh root@81.0.247.178 bash /opt/tob/dev/deploy/uk/release.sh        # main; or release.sh <branch or commit>
```

It fetches the repo, writes the public tree (`scripts/export-public.sh` into `/opt/tob/build`; once the server
clones the public mirror instead, it builds the clone as it is), builds the images while the old world keeps
running, swaps the containers (players are logged out), waits for "Server ready" and purges
`cache-uk.osrstob.com` so browser players get the new cache. That purge needs `CF_API_TOKEN` and `CF_ZONE_ID` in
`.env` (a token with only Zone -> Cache Purge -> Purge, on osrstob.com); without them it prints the dashboard step
instead (Caching -> Configuration -> Custom Purge -> Hostname: `cache-uk.osrstob.com`).

## A hotfix (nobody logged out)

```
ssh root@81.0.247.178 bash /opt/tob/dev/deploy/uk/release.sh hotfix main "$(printf 'the Nylo boss' | base64 -w0)"
```

Builds only the server jar (the `hotfix-out` target, against the cache and generated tables the last release kept),
compares it with what's running (the image's `server.jar` plus the hotfixes already applied) and hands the changed
classes to the hotfix agent in the running world (`tools/hotfix-agent`, a `-javaagent` on the standard Temurin JVM:
it swaps method bodies and adds new classes). The world then broadcasts "A hotfix for <message> has been deployed. -
Server Agent". (The JetBrains Runtime, which could also add methods, was tried and dropped: its image never started on
the UK box - the JVM died without a word, 1 Dec.)

It refuses, and you release instead, when the change since the running build (`/opt/tob/running.ref`) touches the
cache (`pack/`, `gamevals.toml`, `or-cache`), the build (`*.gradle.kts`, `deploy/`, the relay) or resources, changes a
static initialiser (static data is set once, when its class loads), adds or removes fields on a class the server
already has (live objects would get null or 0 rather than their initial value), or adds or removes a method or changes a
class's header (the standard JVM only swaps bodies; a new or dropped Kotlin lambda counts too). Applied hotfixes live in the state
volume (`hotfix/applied`) and are put back if the same container restarts; the next release's new `server.jar`
starts clean. Hotfixes need one release with this setup first (it keeps the generated tables and writes
`running.ref`).

## Looking at it

```
cd /opt/tob/build/deploy/uk
docker compose --env-file /opt/tob/.env ps
docker compose --env-file /opt/tob/.env logs -f game
docker compose --env-file /opt/tob/.env restart game      # a restart without a rebuild
```

## A second world (us.osrstob.com)

Two worlds, one set of accounts: players hop between them with the World Switcher, as in the game. The UK keeps the
accounts; the US world (256) reads and saves them over a private WireGuard link and is otherwise the same server,
built from the same files. Neither the accounts' database nor the world link is ever on a public address.

What to know about it:

- A login on the US world takes a few round trips to the UK (about 90 ms each), a hop a few seconds. Play itself never
  waits for the UK.
- With the UK or the link down, US players keep playing but nobody can log in there; saves wait and are written when
  the link is back. The US world must not be stopped in that state, so `release.sh` refuses to.
- Release both on the same commit, the UK first (the workflow's `both`), as they share the database's layout.

Setting it up, with the new server's address as `<US>`:

1. **DNS and tunnel** (Cloudflare): an A record `us.osrstob.com` -> `<US>`, DNS only (grey cloud), and a tunnel
   `tob-us` with `play-us.osrstob.com` -> `http://relay:43595` and `cache-us.osrstob.com` -> `http://cache:8090`.
2. **Server**, as in "First time" but stopping before `release.sh`:
   ```
   ssh root@<US>
   git clone https://github.com/degen19/tob_practice_mode.git /opt/tob/dev
   bash /opt/tob/dev/deploy/uk/setup.sh
   ```
3. **The link.** Print each server's public key, then give each the other's:
   ```
   bash /opt/tob/dev/deploy/uk/link.sh key                                # on both
   bash /opt/tob/dev/deploy/uk/link.sh accounts <US key>                  # on the UK
   bash /opt/tob/dev/deploy/uk/link.sh world <UK key> 81.0.247.178        # on the US: ends with three pings
   ```
4. **`/opt/tob/.env`.** `LINK_KEY` is the same on both: `openssl rand -hex 32`, once.
   - UK: `LINK_KEY=...` and `LINK_IP=10.66.0.1`
   - US: `LINK_KEY=...`, `LINK_HOST=10.66.0.1`, `WORLD_ID=256`, `CACHE_HOST=cache-us.osrstob.com` and its own
     `TUNNEL_TOKEN`
5. **The same RSA keys**, so one launcher and one browser client fit both worlds. On the US, before its first start:
   ```
   docker volume create --label com.docker.compose.project=tob-uk --label com.docker.compose.volume=state tob-uk_state
   ```
   then from a PC that can log in to both:
   ```
   scp -3 root@81.0.247.178:/var/lib/docker/volumes/tob-uk_state/_data/{game,client}.key root@<US>:/var/lib/docker/volumes/tob-uk_state/_data/
   ```
6. **Release** the UK, then the US (`release.sh` on each). The UK's log says `World 256 (...) may link to this world's
   accounts`; the US prints the same `Modulus for server.json` as the UK. For releases from GitHub, repeat "Releases
   from GitHub" on the US with the secrets `US_SSH_KEY` and `US_HOST`.
7. **Show it to players**: add to `web/site/server.json`:
   ```
   "worlds": [
     { "id": 255, "host": "uk.osrstob.com", "activity": "ToB Practice - UK", "location": 1, "websocket": "wss://play-uk.osrstob.com" },
     { "id": 256, "host": "us.osrstob.com", "activity": "ToB Practice - US", "location": 0, "websocket": "wss://play-us.osrstob.com" }
   ]
   ```
   The launcher (the release that knows `worlds`) starts on whichever answers quickest. Older launchers stay on the UK.

`tools/two-worlds/test.ps1` runs both worlds on one PC with the link's delay between them and hops back and forth.

## When the dev repo goes private

The server can't fetch the dev repo once it's private. Point `/opt/tob/dev` at the public mirror
(`git -C /opt/tob/dev remote set-url origin https://github.com/<owner>/<public repo>.git`); `release.sh` then builds it
directly (the mirror has no export script).

## Releases from GitHub

Actions -> "UK - release" runs `release.sh` on the server, so a release needs nobody at a terminal. It logs in with a
key the server accepts for that one command only. One-time setup, on the server:

```
ssh-keygen -t ed25519 -N "" -C "github uk-release" -f /root/.ssh/uk_release
echo "command=\"bash /opt/tob/dev/deploy/uk/release.sh\",no-port-forwarding,no-agent-forwarding,no-X11-forwarding,no-pty $(cat /root/.ssh/uk_release.pub)" >> /root/.ssh/authorized_keys
cat /root/.ssh/uk_release
```

Paste the private key it prints into the repo secret `UK_SSH_KEY`, then delete it from the server
(`rm /root/.ssh/uk_release /root/.ssh/uk_release.pub`). With `CF_API_TOKEN` and `CF_ZONE_ID` in `/opt/tob/.env` the
release also purges `cache-uk.osrstob.com` itself.

The workflow's inputs:

- **mode** `release` (default): builds, then gives players a 15 minute in-game countdown (the client's reboot timer,
  plus a broadcast at 15, 10, 5 and 1 minutes) before restarting. `release-now` restarts without the countdown.
  `notice` only broadcasts the message (for hot fixes, which need no restart).
  `logs` changes nothing: it prints the running world's last log lines (up to 200) that contain the message text,
  or the last 200 with no message. Lines mentioning a token are dropped. A restart starts the log afresh.
- **message**: the restart reason or the notice text, shown in game.
- **ref**: what to release, `main` by default.
- **world**: `uk` (default), `us` or `both` (the UK first, then the US).

The world reads these from files in `/srv/tob/state/control` (`content/other/server-notices`), which `release.sh`
writes with `docker compose exec`.
