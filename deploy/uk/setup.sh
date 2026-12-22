#!/bin/bash
# One-time setup of the UK server (Ubuntu 24.04, as root): Docker, a swap file, the firewall and /opt/tob.
# The repo is already cloned at /opt/tob/dev (README.md, step 1).
set -euo pipefail
[ "$(id -u)" = 0 ] || { echo "run as root" >&2; exit 1; }

apt-get update -q
DEBIAN_FRONTEND=noninteractive apt-get install -y -q docker.io docker-buildx docker-compose-v2 git ufw curl
systemctl enable --now docker

# the build and a running server together can pass 8 GB
if ! swapon --show | grep -q /swapfile; then
    fallocate -l 4G /swapfile
    chmod 600 /swapfile
    mkswap /swapfile >/dev/null
    swapon /swapfile
    grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

# SSH and the game port (launcher players). The relay and the cache host are only reached through the tunnel.
ufw allow OpenSSH
ufw allow 43594/tcp
ufw --force enable

if [ ! -f /opt/tob/.env ]; then
    install -m 600 /opt/tob/dev/deploy/uk/env.example /opt/tob/.env
fi
echo
echo "Setup done. Next: put the tunnel token in /opt/tob/.env (nano /opt/tob/.env), then run"
echo "  bash /opt/tob/dev/deploy/uk/release.sh"
