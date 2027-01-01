#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
tmp="$(mktemp -d)"
cleanup() {
  rm -rf "$tmp"
}
trap cleanup EXIT

home="$tmp/home"
root="$tmp/root"
fake_bin="$tmp/bin"
game_app="$home/Library/Application Support/Steam/steamapps/common/sid meier's civilization v/Civilization V.app"
game_bin="$game_app/Contents/MacOS/Civilization V"
direct_wrapper="$game_app/Contents/MacOS/DirectCivVLauncher"
game_plist="$game_app/Contents/Info.plist"

mkdir -p \
  "$fake_bin" \
  "$root/profiles/stable/MODS/Dummy Mod" \
  "$root/backups" \
  "$(dirname "$game_bin")" \
  "$game_app/Contents/Assets" \
  "$home/Library/Application Support/Sid Meier's Civilization 5/cache"

cp "$repo_root/clear-civ5-cache.sh" "$root/clear-civ5-cache.sh"
chmod +x "$root/clear-civ5-cache.sh"
touch "$root/profiles/stable/MODS/Dummy Mod/Dummy Mod.modinfo"

cat > "$fake_bin/pgrep" <<'SH'
#!/usr/bin/env bash
exit 1
SH
chmod +x "$fake_bin/pgrep"

# Keep the preferences test inside its temporary fixture.
cat > "$fake_bin/defaults" <<'SH'
#!/usr/bin/env bash
set -eu
case "$1" in
  write) printf '%s\n' 1 > "$HOME/$2-$3" ;;
  read) cat "$HOME/$2-$3" ;;
esac
SH
chmod +x "$fake_bin/defaults"
export PATH="$fake_bin:$PATH"

cat > "$fake_bin/open" <<SH
#!/usr/bin/env bash
printf '%s\n' "\$*" > "$tmp/open-called.log"
SH
chmod +x "$fake_bin/open"

cat > "$game_bin" <<SH
#!/usr/bin/env bash
printf 'unexpected naked binary launch\n' > "$tmp/binary-called.log"
sleep 1
SH
chmod +x "$game_bin"

cat > "$game_plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN"
  "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleExecutable</key>
  <string>AppBundleExe</string>
  <key>CFBundleIdentifier</key>
  <string>com.aspyr.civ5xp.steam</string>
</dict>
</plist>
PLIST

PATH="$fake_bin:$PATH" \
HOME="$home" \
CIV5_PROFILE_ROOT="$root" \
  "$repo_root/civ5-profile-switch.sh" stable-launch > "$tmp/stdout.log"

if [[ -f "$tmp/binary-called.log" ]]; then
  echo "expected Steam-routed launch, but the game binary was executed directly" >&2
  exit 1
fi

if [[ ! -f "$tmp/open-called.log" ]]; then
  echo "expected Steam URL launch via open" >&2
  exit 1
fi

if [[ "$(cat "$tmp/open-called.log")" != "steam://rungameid/8930" ]]; then
  echo "expected steam://rungameid/8930, got: $(cat "$tmp/open-called.log")" >&2
  exit 1
fi

bundle_executable="$(/usr/libexec/PlistBuddy -c "Print :CFBundleExecutable" "$game_plist")"
if [[ "$bundle_executable" != "AppBundleExe" ]]; then
  echo "expected CFBundleExecutable to stay AppBundleExe, got: $bundle_executable" >&2
  exit 1
fi

if [[ -e "$direct_wrapper" ]]; then
  echo "expected no direct wrapper to be installed" >&2
  exit 1
fi

HOME="$home" defaults read com.aspyr.gg3 HideOnNextLaunch | grep -F "1" >/dev/null
HOME="$home" defaults read com.aspyr.civ5xp.steam HideOnNextLaunch | grep -F "1" >/dev/null
grep -F "Configured Civ V launcher to hide and auto-handoff." "$tmp/stdout.log" >/dev/null
grep -F "Asked Steam to launch Civ V with launcher hidden." "$tmp/stdout.log" >/dev/null
