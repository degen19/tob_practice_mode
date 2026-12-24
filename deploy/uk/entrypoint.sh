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
