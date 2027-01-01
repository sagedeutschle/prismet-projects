#!/usr/bin/env bash
set -euo pipefail

ROOT="${CIV5_PROFILE_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)}"
SUPPORT_DIR="$HOME/Library/Application Support/Sid Meier's Civilization 5"
LIVE_MODS="$SUPPORT_DIR/MODS"
PROFILES_DIR="$ROOT/profiles"
BACKUP_DIR="$ROOT/backups/profile-switch"
ACTIVE_FILE="$ROOT/active-profile.txt"
CIV_APP="$HOME/Library/Application Support/Steam/steamapps/common/sid meier's civilization v/Civilization V.app"
CIV_EXE="$CIV_APP/Contents/MacOS/Civilization V"
CIV_DIRECT_EXE="$CIV_APP/Contents/MacOS/DirectCivVLauncher"
CIV_ASSETS="$CIV_APP/Contents/Assets"
CIV_PLIST="$CIV_APP/Contents/Info.plist"

usage() {
  cat <<'USAGE'
Usage:
  civ5-profile-switch.sh stable
  civ5-profile-switch.sh unstable
  civ5-profile-switch.sh vanilla
  civ5-profile-switch.sh stable-launch
  civ5-profile-switch.sh unstable-launch
  civ5-profile-switch.sh vanilla-launch
  civ5-profile-switch.sh status
  civ5-profile-switch.sh launch

Profiles:
  stable    Safe native Mac stack.
  unstable  Native Mac experiments. No DLL/EXE mods, but crash-prone maps/art are included.
  vanilla   Empty MODS folder.

Launches use Steam with the Aspyr launcher set to hide.
USAGE
}

profile_dir_for() {
  case "$1" in
    stable) echo "$PROFILES_DIR/stable/MODS" ;;
    unstable|unstable-native) echo "$PROFILES_DIR/unstable-native/MODS" ;;
    vanilla) echo "$PROFILES_DIR/vanilla/MODS" ;;
    *) return 1 ;;
  esac
}

active_processes() {
  pgrep -ifl "/Civilization V\\.app|Civilization V|CivilizationV|Civ5XP|Civ5" 2>/dev/null \
    | grep -v "pgrep -ifl" \
    | grep -v "rg -i" \
    | grep -v "civ5-profile-switch" \
    | grep -v "Civ V Mod Profiles" \
    || true
}

require_game_closed() {
  local found
  found="$(active_processes)"
  if [[ -n "$found" ]]; then
    echo "Civ V appears to be running. Quit Civ V before switching profiles:" >&2
    echo "$found" >&2
    exit 1
  fi
}

clear_cache() {
  "$ROOT/clear-civ5-cache.sh" >/dev/null
}

list_live_mods() {
  if [[ ! -d "$LIVE_MODS" ]]; then
    return
  fi
  find "$LIVE_MODS" -maxdepth 2 -name '*.modinfo' -print \
    | sed -E 's#.*/MODS/([^/]+)/.*#- \1#' \
    | sort
}

switch_profile() {
  local profile="$1"
  local source_dir
  source_dir="$(profile_dir_for "$profile")" || {
    echo "Unknown profile: $profile" >&2
    usage >&2
    exit 2
  }

  if [[ ! -d "$source_dir" ]]; then
    echo "Missing profile folder: $source_dir" >&2
    exit 1
  fi

  if find "$source_dir" -type f \( -iname '*.dll' -o -iname '*.exe' \) | grep -q .; then
    echo "Refusing profile: contains Windows DLL/EXE files." >&2
    exit 1
  fi

  require_game_closed

  mkdir -p "$SUPPORT_DIR" "$BACKUP_DIR"
  local stamp
  stamp="$(date +%Y%m%d-%H%M%S)"
  if [[ -e "$LIVE_MODS" ]]; then
    ditto "$LIVE_MODS" "$BACKUP_DIR/live-MODS-$stamp"
    rm -rf "$LIVE_MODS"
  fi
  mkdir -p "$LIVE_MODS"
  ditto "$source_dir" "$LIVE_MODS"
  clear_cache
  echo "$profile" > "$ACTIVE_FILE"

  echo "Active Civ V profile: $profile"
  echo "Live mods:"
  if ! list_live_mods | grep -q .; then
    echo "- none"
  else
    list_live_mods
  fi
}

status() {
  echo "Active profile marker: $(cat "$ACTIVE_FILE" 2>/dev/null || echo unknown)"
  echo "Live MODS folder: $LIVE_MODS"
  echo "Live mods:"
  if ! list_live_mods | grep -q .; then
    echo "- none"
  else
    list_live_mods
  fi
}

configure_hidden_launcher() {
  if [[ ! -f "$CIV_PLIST" ]]; then
    echo "Civ V Info.plist not found: $CIV_PLIST" >&2
    exit 1
  fi

  local changed=0
  if [[ -e "$CIV_DIRECT_EXE" ]]; then
    rm -f "$CIV_DIRECT_EXE"
    changed=1
  fi

  local current_executable
  current_executable="$(/usr/libexec/PlistBuddy -c "Print :CFBundleExecutable" "$CIV_PLIST" 2>/dev/null || true)"
  if [[ "$current_executable" != "AppBundleExe" ]]; then
    mkdir -p "$ROOT/backups/direct-launch-plist"
    local stamp backup
    stamp="$(date +%Y%m%d-%H%M%S)"
    backup="$ROOT/backups/direct-launch-plist/Info-$stamp.plist"
    cp "$CIV_PLIST" "$backup"
    /usr/libexec/PlistBuddy -c "Set :CFBundleExecutable AppBundleExe" "$CIV_PLIST"
    echo "Original launcher plist backed up to: $backup"
    changed=1
  fi

  if [[ "$changed" == "1" ]]; then
    touch "$CIV_APP"
    /usr/bin/codesign --force --deep --sign - "$CIV_APP" >/dev/null 2>&1 || true
  fi

  defaults write com.aspyr.gg3 HideOnNextLaunch -bool true
  defaults write com.aspyr.civ5xp.steam HideOnNextLaunch -bool true
  echo "Configured Civ V launcher to hide and auto-handoff."
}

launch_game() {
  if [[ ! -x "$CIV_EXE" ]]; then
    echo "Civ V executable not found: $CIV_EXE" >&2
    exit 1
  fi
  if [[ ! -d "$CIV_ASSETS" ]]; then
    echo "Civ V assets folder not found: $CIV_ASSETS" >&2
    exit 1
  fi

  local running
  running="$(active_processes)"
  if [[ -n "$running" ]]; then
    echo "Civ V already appears to be running:"
    echo "$running"
    return 0
  fi

  configure_hidden_launcher
  open "steam://rungameid/8930"
  echo "Asked Steam to launch Civ V with launcher hidden."
}

cmd="${1:-}"
case "$cmd" in
  stable|unstable|unstable-native|vanilla)
    switch_profile "$cmd"
    ;;
  stable-launch)
    switch_profile stable
    launch_game
    ;;
  unstable-launch|unstable-native-launch)
    switch_profile unstable
    launch_game
    ;;
  vanilla-launch)
    switch_profile vanilla
    launch_game
    ;;
  status)
    status
    ;;
  launch)
    launch_game
    ;;
  -h|--help|help|"")
    usage
    ;;
  *)
    echo "Unknown command: $cmd" >&2
    usage >&2
    exit 2
    ;;
esac
