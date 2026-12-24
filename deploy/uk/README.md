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

The world reads these from files in `/srv/tob/state/control` (`content/other/server-notices`), which `release.sh`
writes with `docker compose exec`.
