#!/bin/bash
# release.sh [ref]: builds [ref] of the repo (main by default) and (re)starts the UK world, then purges
# cache-uk.osrstob.com so browser players get the new cache. Run on the server as root.
set -euo pipefail

# all in a function: bash reads it whole before running it, and the checkout below rewrites this file
release() {
    local ref=${1:-main} src compose started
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

    compose="docker compose -f /opt/tob/$src/deploy/uk/compose.yml --env-file /opt/tob/.env"
    $compose build
    started=$(date -u +%Y-%m-%dT%H:%M:%SZ)
    $compose up -d --remove-orphans

    echo "Waiting for the server..."
    for _ in $(seq 1 60); do
        if $compose logs --since "$started" game 2>/dev/null | grep -q "Server ready in"; then break; fi
        sleep 5
    done
    $compose logs --since "$started" game | grep -E "Modulus for server.json|Server ready in" || {
        echo "The server didn't report ready in 5 minutes: $compose logs game" >&2; exit 1; }

    if [ -n "${CF_API_TOKEN:-}" ] && [ -n "${CF_ZONE_ID:-}" ]; then
        curl -fsS -X POST "https://api.cloudflare.com/client/v4/zones/$CF_ZONE_ID/purge_cache" \
            -H "Authorization: Bearer $CF_API_TOKEN" -H "Content-Type: application/json" \
            --data '{"hosts":["cache-uk.osrstob.com"]}' | grep -q '"success":true' \
            && echo "Purged cache-uk.osrstob.com." \
            || echo "The purge failed: purge cache-uk.osrstob.com in Cloudflare (Caching -> Configuration -> Custom Purge -> Hostname)."
    else
        echo "Now purge cache-uk.osrstob.com in Cloudflare: Caching -> Configuration -> Custom Purge -> Hostname."
    fi
}

release "$@"
exit
