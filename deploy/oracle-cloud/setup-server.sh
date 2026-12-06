#!/usr/bin/env bash
# One-time setup for a fresh Oracle Cloud Ubuntu VM (22.04 or 24.04, ARM or x86).
# Installs Docker, opens the backend ports in the VM firewall and adds swap.
#
#   bash setup-server.sh
#
# Safe to run again.
set -euo pipefail

PORTS="${PORTS:-22 80 443 31201}"

echo "==> Installing Docker"
if ! command -v docker >/dev/null 2>&1; then
  curl -fsSL https://get.docker.com | sudo sh
fi
sudo usermod -aG docker "$USER"
sudo systemctl enable --now docker

echo "==> Opening ports in the VM firewall: $PORTS"
# Oracle's Ubuntu images block every port except 22 with iptables rules,
# even after you open the port in the VCN security list.
sudo apt-get install -y iptables-persistent netfilter-persistent >/dev/null 2>&1 || true
for p in $PORTS; do
  if ! sudo iptables -C INPUT -p tcp --dport "$p" -m state --state NEW -j ACCEPT 2>/dev/null; then
    sudo iptables -I INPUT -p tcp --dport "$p" -m state --state NEW -j ACCEPT
  fi
done
sudo netfilter-persistent save

echo "==> Adding 4 GB swap (helps the first build on small machines)"
if [ ! -f /swapfile ]; then
  sudo fallocate -l 4G /swapfile
  sudo chmod 600 /swapfile
  sudo mkswap /swapfile >/dev/null
  sudo swapon /swapfile
  echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab >/dev/null
fi

echo "==> Setting time zone to Asia/Kolkata"
sudo timedatectl set-timezone Asia/Kolkata || true

echo
echo "Done. Log out and SSH in again so the docker group applies, then:"
echo "  cd ~/code-setu-app/deploy/oracle-cloud"
echo "  cp .env.example .env && nano .env"
echo "  docker compose up -d --build"
