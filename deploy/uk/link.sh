#!/bin/bash
# The private link (WireGuard) between the world that keeps the accounts and another world. README.md, "A second world".
# link.sh key                               prints this server's public key, making the pair the first time
# link.sh accounts <other's public key>     on the accounts' world (10.66.0.1): lets the other world (10.66.0.2) in
# link.sh world <accounts' public key> <accounts' public address>     on the other world: connects to it
set -euo pipefail
[ "$(id -u)" = 0 ] || { echo "run as root" >&2; exit 1; }

ACCOUNTS_IP=10.66.0.1
WORLD_IP=10.66.0.2
PORT=51820
DIR=/etc/wireguard

key() {
    command -v wg >/dev/null || DEBIAN_FRONTEND=noninteractive apt-get install -y -q wireguard-tools iptables >/dev/null
    [ -s "$DIR/private" ] || (umask 077; wg genkey > "$DIR/private")
    wg pubkey < "$DIR/private"
}

is_key() { [[ $1 =~ ^[A-Za-z0-9+/]{43}=$ ]] || { echo "not a WireGuard public key: $1" >&2; exit 1; }; }

up() {
    # Docker publishes ports on the link's address, so after a reboot the link has to be there first
    mkdir -p /etc/systemd/system/docker.service.d
    printf '[Unit]\nWants=wg-quick@wg0.service\nAfter=wg-quick@wg0.service\n' > /etc/systemd/system/docker.service.d/link.conf
    systemctl daemon-reload
    systemctl enable -q wg-quick@wg0
    systemctl restart wg-quick@wg0
    echo "The link is up on this side: $(ip -4 -br addr show wg0)"
}

accounts() {
    is_key "$1"
    key >/dev/null
    (umask 077; cat > "$DIR/wg0.conf") <<CONF
[Interface]
Address = $ACCOUNTS_IP/24
ListenPort = $PORT
PrivateKey = $(cat "$DIR/private")
# the database there trusts whoever reaches it: nothing gets to this address but over the link
PostUp = iptables -t raw -I PREROUTING ! -i wg0 -d $ACCOUNTS_IP -j DROP
PostDown = iptables -t raw -D PREROUTING ! -i wg0 -d $ACCOUNTS_IP -j DROP

[Peer]
PublicKey = $1
AllowedIPs = $WORLD_IP/32
CONF
    ufw allow "$PORT/udp" >/dev/null
    up
}

world() {
    is_key "$1"
    key >/dev/null
    (umask 077; cat > "$DIR/wg0.conf") <<CONF
[Interface]
Address = $WORLD_IP/24
PrivateKey = $(cat "$DIR/private")

[Peer]
PublicKey = $1
Endpoint = $2:$PORT
AllowedIPs = $ACCOUNTS_IP/32
PersistentKeepalive = 25
CONF
    up
    ping -c 3 -W 3 "$ACCOUNTS_IP" || { echo "The accounts' world doesn't answer yet: is link.sh accounts done there?" >&2; exit 1; }
}

case "${1:-}" in
    key) key ;;
    accounts) accounts "${2:?the other world\'s public key}" ;;
    world) world "${2:?the accounts\' world\'s public key}" "${3:?its public address}" ;;
    *) sed -n 2,5p "$0" >&2; exit 1 ;;
esac
