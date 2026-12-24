#!/bin/sh
# Keeps what must outlive an image rebuild in the state volume: the RSA keys (the modulus the launcher and the
# browser client are built with), the database and the room recordings. Then starts the relay and the server.
set -e
state=/srv/tob/state
mkdir -p "$state/postgres" "$state/recordings"
for key in game.key client.key; do
    [ -f "$state/$key" ] || cp ".data/$key" "$state/$key"
    ln -sf "$state/$key" ".data/$key"
done
rm -rf .data/recordings && ln -s "$state/recordings" .data/recordings
echo "Modulus for server.json: $(sed -n 's/.*Modulus: *//p' "$state/client.key")"
# another world than game.yml's (WORLD_ID in .env): its number, and the accounts of the world at LINK_HOST
if [ -n "$WORLD_ID" ]; then
    sed -i "s/^world: .*/world: $WORLD_ID/" game.yml
fi
if [ -z "$OPENRUNE_LINK_KEY" ]; then
    # not linked to any other world: this one is the only one there is
    sed -i "/^  - { id: /{/id: ${WORLD_ID:-255},/!d}" game.yml
fi
if [ -n "$LINK_HOST" ]; then
    sed -i "s/^  same-instance: true/  same-instance: false/" game.yml
    export OPENRUNE_CENTRAL_HOST="$LINK_HOST" OPENRUNE_WORLD_KEY="$OPENRUNE_LINK_KEY"
    db="jdbc:postgresql://$LINK_HOST:55432/postgres?connectTimeout=5\\&socketTimeout=30\\&tcpKeepAlive=true\\&reWriteBatchedInserts=true\\&ApplicationName=world-$WORLD_ID"
    grep -q '^    jdbc-url:' game.yml || sed -i "s|^    pool-size: .*|&\\n    jdbc-url: \"$db\"\\n    user: \"postgres\"\\n    password: \"postgres\"|" game.yml
elif [ -n "$OPENRUNE_LINK_KEY" ]; then
    # this world keeps the accounts: the linked worlds' way to its database (published on the private link only)
    ( while :; do java -Xmx64m -cp /opt/relay LinkForward 55432 "$state/postgres" || true; sleep 5; done ) &
fi
# the browser relay: WebSocket on 43595 (the tunnel's play-uk) to the game port, each player's address passed on
(
    while :; do
        java -Xmx128m -cp /opt/relay WsRelay "origins=$RELAY_ORIGINS" listen=0.0.0.0:43595 game=127.0.0.1:43594 \
            proxy=v1 client-ip-header=CF-Connecting-IP ${SOLO_RELAY:+solo=$SOLO_RELAY} || true
        sleep 5
    done
) &
# the hotfix agent swaps changed method bodies in while the world runs (release.sh hotfix); its state outlives the container
exec java -javaagent:hotfix-agent.jar="$state/hotfix" -Dhotfix.base=server.jar $JAVA_OPTS -jar server.jar
