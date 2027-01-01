#!/usr/bin/env bash
set -euo pipefail

support_dir="$HOME/Library/Application Support/Sid Meier's Civilization 5"
cache_dir="$support_dir/cache"
script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
backup_root="${CIV5_CACHE_BACKUP_ROOT:-$script_dir/backups/cache}"
stamp="$(date +%Y%m%d-%H%M%S)"

mkdir -p "$support_dir" "$backup_root"

if [[ -d "$cache_dir" ]]; then
  backup_dir="$backup_root/cache-$stamp"
  mv "$cache_dir" "$backup_dir"
  echo "Moved cache to: $backup_dir"
else
  echo "No cache folder found."
fi

mkdir -p "$cache_dir"
echo "Ready: $cache_dir"
