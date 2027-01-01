#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Usage: $0 /path/to/extracted-mod-folder" >&2
  exit 2
fi

source_dir="$1"
mods_dir="$HOME/Library/Application Support/Sid Meier's Civilization 5/MODS"

if [[ ! -d "$source_dir" ]]; then
  echo "Not a directory: $source_dir" >&2
  exit 2
fi

if find "$source_dir" -type f \( -iname '*.dll' -o -iname '*.exe' \) | grep -q .; then
  echo "Refusing install: this mod contains Windows binary files." >&2
  echo "Native Mac Civ V should not use DLL/EXE-based mods." >&2
  exit 1
fi

modinfo_path="$(find "$source_dir" -maxdepth 2 -type f -iname '*.modinfo' -print -quit)"
if [[ -z "$modinfo_path" ]]; then
  echo "Refusing install: no .modinfo file found near the top of the folder." >&2
  echo "Extract the .civ5mod/.zip/.7z first, then pass the extracted mod folder." >&2
  exit 1
fi

mkdir -p "$mods_dir"
mod_folder="$(basename "$modinfo_path" .modinfo)"
dest="$mods_dir/$mod_folder"

if [[ -e "$dest" ]]; then
  echo "Refusing install: destination already exists: $dest" >&2
  echo "Remove or archive the old copy first." >&2
  exit 1
fi

cp -R "$source_dir" "$dest"
echo "Installed mod folder: $dest"
