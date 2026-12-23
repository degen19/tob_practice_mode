#!/bin/bash
# release.sh [release|release-now] [ref] [message-base64]: builds [ref] of the repo (main by default), then
# restarts this server's world and purges its cache host so browser players get the new cache. "release" gives
# players a 15 minute in-game countdown before the restart, with the message as the reason; "release-now" doesn't.
# release.sh notice <message-base64>: broadcasts the message in game.
# release.sh logs [ref] [filter-base64]: prints the running world's last log lines (up to 200) that contain the filter
# text, or the last 200 lines with no filter; nothing is changed. [ref] is ignored (the workflow always passes one).
# release.sh hotfix [ref] [message-base64]: swaps [ref]'s changed classes into the running world, nobody logged out
# (tools/hotfix-agent); refuses anything a class swap can't carry (the cache, resources, static data, fields).
# Run on the server as root; the GitHub key's forced command passes its arguments as SSH_ORIGINAL_COMMAND.
set -euo pipefail

CONTROL=/srv/tob/state/control
COUNTDOWN=900

compose_for() {
    local link=""
    if [ -f "/opt/tob/$1/deploy/uk/link.yml" ] && grep -q '^LINK_IP=.' /opt/tob/.env; then link=" -f /opt/tob/$1/deploy/uk/link.yml"; fi
    echo "docker compose -f /opt/tob/$1/deploy/uk/compose.yml$link --env-file /opt/tob/.env"
}

decode() { [ -z "${1:-}" ] || printf '%s' "$1" | base64 -d 2>/dev/null | tr -d '\r\n' | cut -c1-200; }

# tells the running world to do something: a file in its control folder (content/other/server-notices)
signal() {
    local compose name=$1 text=$2 src
    for src in build dev; do [ -f "/opt/tob/$src/deploy/uk/compose.yml" ] && break; done
    compose=$(compose_for "$src")
    [ -n "$($compose ps -q --status running game 2>/dev/null)" ] || return 1
    printf '%s\n' "$text" | $compose exec -T game sh -c \
        "mkdir -p $CONTROL && cat > $CONTROL/$name.tmp && mv $CONTROL/$name.tmp $CONTROL/$name"
}

notice() {
    local text
    text=$(decode "${1:-}")
    [ -n "$text" ] || { echo "notice needs a message" >&2; exit 1; }
    signal notice "$text" && echo "Broadcast: $text" || { echo "The world isn't running" >&2; exit 1; }
}

logs() {
    local compose src filter
    filter=$(decode "${1:-}")
    for src in build dev; do [ -f "/opt/tob/$src/deploy/uk/compose.yml" ] && break; done
    compose=$(compose_for "$src")
    [ -n "$($compose ps -q game 2>/dev/null)" ] || { echo "The world isn't running" >&2; exit 1; }
    # the tunnel token never leaves the box, even if something logged it
    $compose logs --no-color --tail 20000 game 2>&1 | grep -v -i token | grep -F -i -- "${filter:-}" | tail -200
}

# a linked world saves its players over the link when it stops: with the link down, stopping it would lose them
link_answers() {
    [ -z "${LINK_HOST:-}" ] || timeout 5 bash -c "</dev/tcp/$LINK_HOST/55432" 2>/dev/null || {
        echo "The accounts' world ($LINK_HOST) doesn't answer: not restarting, its players' saves would have nowhere to go" >&2
        exit 1
    }
}

# all in a function: bash reads it whole before running it, and the checkout below rewrites this file
release() {
    local countdown=$1 ref=${2:-main} reason src compose started
    reason=$(decode "${3:-}")
    [[ $ref =~ ^[A-Za-z0-9._/-]+$ ]] || { echo "bad ref: $ref" >&2; exit 1; }
    cd /opt/tob
    [ -s .env ] && grep -q '^TUNNEL_TOKEN=.' .env || { echo "put the tunnel token in /opt/tob/.env first" >&2; exit 1; }
    set -a; . ./.env; set +a

    git -C dev fetch -q origin
    git -C dev checkout -q --detach "origin/$ref" 2>/dev/null || git -C dev checkout -q --detach "$ref"
    echo "Building $(git -C dev log --oneline -1)"

    # the dev repo carries the bots: the world runs the public tree (no bot code) its export script writes
    src=dev
    if [ -x dev/scripts/export-public.sh ]; then
        if [ ! -d build/.git ]; then
            git init -q build
            git -C build config user.name "tob-uk"
            git -C build config user.email "tob-uk@localhost"
        fi
        dev/scripts/export-public.sh /opt/tob/build HEAD
        src=build
    fi

    compose=$(compose_for "$src")
    $compose build

    link_answers
    if [ "$countdown" = yes ] && signal reboot "$COUNTDOWN
$reason"; then
        echo "Players have a $((COUNTDOWN / 60)) minute countdown; restarting after it."
        sleep $((COUNTDOWN + 10))
        link_answers
    fi
    started=$(date -u +%Y-%m-%dT%H:%M:%SZ)
    $compose up -d --remove-orphans

    echo "Waiting for the server..."
    for _ in $(seq 1 60); do
        if $compose logs --since "$started" game 2>/dev/null | grep -q "Server ready in"; then break; fi
        sleep 5
    done
    boot=$($compose logs --since "$started" game 2>&1 || true)
    grep -m1 "Modulus for server.json" <<<"$boot" || true
    grep -m1 "Server ready in" <<<"$boot" || {
        echo "The server didn't report ready in 5 minutes: $compose logs game" >&2
        $compose logs --since "$started" --tail 80 game >&2
        exit 1
    }
    git -C dev rev-parse HEAD > /opt/tob/running.ref

    local cache_host=${CACHE_HOST:-cache-uk.osrstob.com}
    if [ -n "${CF_API_TOKEN:-}" ] && [ -n "${CF_ZONE_ID:-}" ]; then
        curl -fsS -X POST "https://api.cloudflare.com/client/v4/zones/$CF_ZONE_ID/purge_cache" \
            -H "Authorization: Bearer $CF_API_TOKEN" -H "Content-Type: application/json" \
            --data "{\"hosts\":[\"$cache_host\"]}" | grep -q '"success":true' \
            && echo "Purged $cache_host." \
            || echo "The purge failed: purge $cache_host in Cloudflare (Caching -> Configuration -> Custom Purge -> Hostname)."
    else
        echo "Now purge $cache_host in Cloudflare: Caching -> Configuration -> Custom Purge -> Hostname."
    fi
}

# the build release() would make, but swapped into the running world class by class instead of restarting it
hotfix() {
    local ref=${1:-main} reason src compose running work name result
    reason=$(decode "${2:-}")
    [[ $ref =~ ^[A-Za-z0-9._/-]+$ ]] || { echo "bad ref: $ref" >&2; exit 1; }
    cd /opt/tob
    [ -s running.ref ] || { echo "no record of what's running: release once first" >&2; exit 1; }
    running=$(cat running.ref)

    git -C dev fetch -q origin
    git -C dev checkout -q --detach "origin/$ref" 2>/dev/null || git -C dev checkout -q --detach "$ref"
    echo "Hotfixing $(git -C dev log --oneline -1) over ${running:0:8}"
    local blocked
    blocked=$(git -C dev diff --name-only "$running" HEAD -- | grep -E '(^|/)pack/|gamevals\.toml$|^or-cache/|^\.data/|^deploy/|^web/relay/|\.gradle\.kts$|^gradle' || true)
    if [ -n "$blocked" ]; then
        echo "Not hotfixable (the cache or the build changed), release instead:" >&2
        printf '  %s\n' $blocked >&2
        exit 3
    fi

    src=dev
    if [ -x dev/scripts/export-public.sh ]; then dev/scripts/export-public.sh /opt/tob/build HEAD; src=build; fi
    compose=$(compose_for "$src")
    [ -n "$($compose ps -q --status running game 2>/dev/null)" ] || { echo "The world isn't running" >&2; exit 1; }

    work=$(mktemp -d)
    trap 'rm -rf "$work"' RETURN
    DOCKER_BUILDKIT=1 docker build -f "/opt/tob/$src/deploy/uk/Dockerfile" --target hotfix-out -o "type=local,dest=$work/new" "/opt/tob/$src"
    $compose exec -T game cat /srv/tob/server.jar > "$work/running.jar"
    mkdir -p "$work/applied"
    $compose exec -T game sh -c 'cd /srv/tob/state/hotfix 2>/dev/null && tar -cf - applied || tar -cf - -T /dev/null' | tar -xf - -C "$work"
    docker run --rm -v "$work:/w" -v "/opt/tob/$src/tools/hotfix-agent/src:/t:ro" eclipse-temurin:21-jdk-noble \
        java /t/org/rsmod/hotfix/HotfixDiff.java /w/running.jar /w/applied /w/new/server.jar /w/hotfix.jar || exit $?

    name="hotfix-$(date -u +%Y%m%d%H%M%S)"
    $compose exec -T game sh -c "mkdir -p /srv/tob/state/hotfix/incoming && cat > /srv/tob/state/hotfix/incoming/$name.jar" < "$work/hotfix.jar"
    $compose exec -T game touch "/srv/tob/state/hotfix/incoming/$name.go"
    for _ in $(seq 1 60); do
        result=$($compose exec -T game cat "/srv/tob/state/hotfix/incoming/$name.result" 2>/dev/null || true)
        [ -n "$result" ] && break
        sleep 1
    done
    echo "Agent: ${result:-no answer in 60 seconds}"
    case "$result" in
        ok*)
            git -C dev rev-parse HEAD > /opt/tob/running.ref
            [ -n "$reason" ] && signal notice "A hotfix for $reason has been deployed. - Server Agent" && echo "Broadcast the hotfix notice."
            ;;
        *) exit 1 ;;
    esac
}

main() {
    case "${1:-release}" in
        notice) notice "${2:-}" ;;
        hotfix) hotfix "${2:-}" "${3:-}" ;;
        logs) logs "${3:-}" ;;
        release-now) release no "${2:-}" "${3:-}" ;;
        release) release yes "${2:-}" "${3:-}" ;;
        *) release yes "$1" "${2:-}" ;;
    esac
}

# shellcheck disable=SC2086
if [ -n "${SSH_ORIGINAL_COMMAND:-}" ]; then main $SSH_ORIGINAL_COMMAND; else main "$@"; fi; exit
