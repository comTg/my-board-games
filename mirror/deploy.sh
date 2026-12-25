#!/usr/bin/env bash
# Install or update the update server on a Windows machine reachable over SSH, from an administrator account.
# Usage: bash mirror/deploy.sh <ssh host> <directory> <node.exe on that machine> <its LAN adapter> [port]
set -euo pipefail
cd "$(dirname "$0")"
host=${1:?ssh host}; dir=${2:?directory, such as D:/Services/qijian}; node=${3:?path of node.exe}; lan=${4:?name of the LAN adapter}; port=${5:-8840}

config=$(mktemp)
trap 'rm -f "$config"' EXIT
key=$(sed -n 's/^qijianCoreKey=\([0-9a-f]*\).*/\1/p' ../gradle.properties)
printf '{"port": %d, "repo": "comTg/my-board-games", "key": "%s"}\n' "$port" "${key:?missing qijianCoreKey}" > "$config"

# PowerShell takes its script as UTF-16, which keeps quoting and non-ASCII adapter names intact on the way.
remote() {
  local script
  script=$(printf '%s' "\$ProgressPreference='SilentlyContinue'; $1" | iconv -f UTF-8 -t UTF-16LE | base64 | tr -d '\r\n')
  ssh "$host" "powershell -NoProfile -ExecutionPolicy Bypass -EncodedCommand $script"
}
remote "New-Item -ItemType Directory -Force '$dir' | Out-Null"
scp -q mirror.mjs Install.ps1 "$host:$dir/"
scp -q "$config" "$host:$dir/config.json"
remote "& '$dir/Install.ps1' -NodePath '$node' -LanInterfaceAlias '$lan'"
