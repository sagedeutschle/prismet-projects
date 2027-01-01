#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
APP="$HOME/Applications/Civ V Mod Profiles.app"
DESKTOP_SHORTCUT="$HOME/Desktop/Civ V Mod Profiles.app"
RUNTIME="$HOME/Library/Application Support/Civ V Mod Profiles"
BACKUP_DIR="$ROOT/backups/native-launcher"
SRC="$ROOT/native/CivVModProfiles.swift"
PLIST="$ROOT/native/Info.plist"
RES="$APP/Contents/Resources"
MACOS="$APP/Contents/MacOS"

mkdir -p "$BACKUP_DIR" "$HOME/Applications"
if [[ -d "$APP" ]]; then
  stamp="$(date +%Y%m%d-%H%M%S)"
  ditto "$APP" "$BACKUP_DIR/Civ V Mod Profiles-$stamp.app"
fi

rm -rf "$APP"
mkdir -p "$RES" "$MACOS"

rm -rf "$RUNTIME/profiles"
mkdir -p "$RUNTIME" "$RUNTIME/backups"
ditto "$ROOT/profiles" "$RUNTIME/profiles"
cp "$ROOT/civ5-profile-switch.sh" "$RUNTIME/civ5-profile-switch.sh"
cp "$ROOT/clear-civ5-cache.sh" "$RUNTIME/clear-civ5-cache.sh"
chmod +x "$RUNTIME/civ5-profile-switch.sh" "$RUNTIME/clear-civ5-cache.sh"
if [[ -f "$ROOT/active-profile.txt" ]]; then
  cp "$ROOT/active-profile.txt" "$RUNTIME/active-profile.txt"
elif [[ ! -f "$RUNTIME/active-profile.txt" ]]; then
  echo "stable" > "$RUNTIME/active-profile.txt"
fi

swiftc "$SRC" -parse-as-library -O -framework Cocoa -o "$MACOS/CivVModProfiles"
cp "$PLIST" "$APP/Contents/Info.plist"
if [[ -f "$ROOT/assets/CivVModProfiles.icns" ]]; then cp "$ROOT/assets/CivVModProfiles.icns" "$RES/CivVModProfiles.icns"; fi
if [[ -f "$ROOT/assets/launcher-icon.png" ]]; then cp "$ROOT/assets/launcher-icon.png" "$RES/launcher-icon.png"; fi

echo "APPL????" > "$APP/Contents/PkgInfo"
/usr/bin/codesign --force --sign - "$APP" >/dev/null 2>&1 || true
touch "$APP"
ln -sfn "$APP" "$DESKTOP_SHORTCUT"
echo "Built: $APP"
