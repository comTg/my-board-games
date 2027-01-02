#!/usr/bin/env bash
# Install or update the update server on a Linux machine with systemd, reachable over SSH by a user with passwordless sudo.
# Usage: bash mirror/deploy.sh <ssh host> [directory] [node on that machine] [port]
# The server is meant for the home network only: let just the local subnet (and your VPN) reach
# TCP <port> and UDP 8840, where phones ask for the address of this server.
set -euo pipefail
cd "$(dirname "$0")"
host=${1:?ssh host}; dir=${2:-/srv/services/qijian}; node=${3:-/opt/node24/bin/node}; port=${4:-8840}

stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
key=$(sed -n 's/^qijianCoreKey=\([0-9a-f]*\).*/\1/p' ../gradle.properties)
printf '{"port": %d, "repo": "comTg/my-board-games", "key": "%s"}\n' "$port" "${key:?missing qijianCoreKey}" > "$stage/config.json"
cp mirror.mjs "$stage/"
sed -e "s#@DIR@#$dir#g" -e "s#@NODE@#$node#g" -e "s#@PORT@#$port#g" qijian.service > "$stage/qijian.service"

tar -cf - -C "$stage" mirror.mjs config.json qijian.service | ssh "$host" "dir='$dir' node='$node' port='$port'; $(cat <<'REMOTE'
set -euo pipefail
[ -x "$node" ] || { echo "Node.js not found at $node"; exit 1; }
src=$(mktemp -d)
trap 'rm -rf "$src"' EXIT
tar -xf - -C "$src"
id -u svc-qijian >/dev/null 2>&1 || sudo useradd --system --user-group --no-create-home --shell /usr/sbin/nologin svc-qijian
sudo install -d -m 750 -o root -g svc-qijian "$dir"
# The service account may only write to its own copy of the published files.
sudo install -d -m 750 -o svc-qijian -g svc-qijian "$dir/data"
for file in mirror.mjs config.json; do
  [ ! -e "$dir/$file" ] || sudo cp -p "$dir/$file" "$dir/$file.prev"
  sudo install -m 640 -o root -g svc-qijian "$src/$file" "$dir/$file"
done
sudo install -m 644 "$src/qijian.service" /etc/systemd/system/qijian.service
sudo systemctl daemon-reload
sudo systemctl enable -q qijian
sudo systemctl restart qijian
for _ in $(seq 20); do
  sleep 1
  health=$(curl -sf -m 2 "http://127.0.0.1:$port/api/health") || continue
  echo "$health"
  exit 0
done
sudo journalctl -u qijian -n 20 --no-pager -o cat
echo "The update server does not answer on port $port; the previous files are in $dir/*.prev"
exit 1
REMOTE
)"
