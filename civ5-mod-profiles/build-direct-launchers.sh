#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
RUNTIME="$HOME/Library/Application Support/Civ V Build Buttons"
APP_DIR="$HOME/Applications"
DESKTOP="$HOME/Desktop"
BACKUP_DIR="$ROOT/backups/direct-build-buttons"
ICON_SRC="$ROOT/assets/launcher-icon.png"
OLD_DESKTOP="$DESKTOP/Civ V Mod Profiles.app"
OLD_APP="$APP_DIR/Civ V Mod Profiles.app"

mkdir -p "$RUNTIME" "$RUNTIME/backups" "$APP_DIR" "$BACKUP_DIR" "$ROOT/assets"

osascript -e 'tell application "Civ V Mod Profiles" to quit' >/dev/null 2>&1 || true

if [[ -L "$OLD_DESKTOP" ]]; then
  rm -f "$OLD_DESKTOP"
fi

rm -rf "$RUNTIME/profiles"
ditto "$ROOT/profiles" "$RUNTIME/profiles"
cp "$ROOT/civ5-profile-switch.sh" "$RUNTIME/civ5-profile-switch.sh"
cp "$ROOT/clear-civ5-cache.sh" "$RUNTIME/clear-civ5-cache.sh"
chmod +x "$RUNTIME/civ5-profile-switch.sh" "$RUNTIME/clear-civ5-cache.sh"

if [[ -f "$ROOT/active-profile.txt" ]]; then
  cp "$ROOT/active-profile.txt" "$RUNTIME/active-profile.txt"
elif [[ ! -f "$RUNTIME/active-profile.txt" ]]; then
  echo "stable" > "$RUNTIME/active-profile.txt"
fi

generate_icon() {
  local label="$1"
  local color="$2"
  local out="$3"
  local iconset="${out%.icns}.iconset"

  rm -rf "$iconset"
  mkdir -p "$iconset"

  python3 - "$ICON_SRC" "$iconset" "$label" "$color" <<'PY'
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

src_path = Path(sys.argv[1])
iconset = Path(sys.argv[2])
label = sys.argv[3]
accent_hex = sys.argv[4].lstrip("#")
accent = tuple(int(accent_hex[i:i+2], 16) for i in (0, 2, 4))

def rounded_mask(size, radius):
    mask = Image.new("L", size, 0)
    draw = ImageDraw.Draw(mask)
    draw.rounded_rectangle((0, 0, size[0] - 1, size[1] - 1), radius=radius, fill=255)
    return mask

base = Image.new("RGBA", (1024, 1024), (15, 23, 42, 0))
draw = ImageDraw.Draw(base)
draw.rounded_rectangle((32, 32, 992, 992), radius=210, fill=(12, 17, 29, 255))
draw.rounded_rectangle((54, 54, 970, 970), radius=188, outline=accent + (255,), width=42)
draw.rounded_rectangle((92, 92, 932, 932), radius=148, fill=(24, 31, 48, 255))

if src_path.exists():
    src = Image.open(src_path).convert("RGBA")
    side = min(src.size)
    left = (src.width - side) // 2
    top = (src.height - side) // 2
    src = src.crop((left, top, left + side, top + side)).resize((760, 760), Image.Resampling.LANCZOS)
    photo_mask = rounded_mask((760, 760), 128)
    src.putalpha(photo_mask)
    base.alpha_composite(src, (132, 108))

overlay = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0))
od = ImageDraw.Draw(overlay)
od.rounded_rectangle((112, 742, 912, 914), radius=72, fill=accent + (238,))
base = Image.alpha_composite(base, overlay)
draw = ImageDraw.Draw(base)

font_paths = [
    "/System/Library/Fonts/Supplemental/Arial Bold.ttf",
    "/System/Library/Fonts/Supplemental/Arial.ttf",
    "/System/Library/Fonts/Helvetica.ttc",
]
font = None
for path in font_paths:
    try:
        font = ImageFont.truetype(path, 84)
        break
    except Exception:
        pass
if font is None:
    font = ImageFont.load_default()

text = label.upper()
bbox = draw.textbbox((0, 0), text, font=font)
tw = bbox[2] - bbox[0]
th = bbox[3] - bbox[1]
draw.text(((1024 - tw) / 2, 812 - th / 2), text, font=font, fill=(255, 255, 255, 255))

sizes = [
    (16, "icon_16x16.png"),
    (32, "icon_16x16@2x.png"),
    (32, "icon_32x32.png"),
    (64, "icon_32x32@2x.png"),
    (128, "icon_128x128.png"),
    (256, "icon_128x128@2x.png"),
    (256, "icon_256x256.png"),
    (512, "icon_256x256@2x.png"),
    (512, "icon_512x512.png"),
    (1024, "icon_512x512@2x.png"),
]
for size, name in sizes:
    base.resize((size, size), Image.Resampling.LANCZOS).save(iconset / name)
PY

  iconutil -c icns -o "$out" "$iconset"
}

make_app() {
  local app_name="$1"
  local command="$2"
  local bundle_suffix="$3"
  local icon="$4"
  local notice="$5"
  local app="$APP_DIR/$app_name.app"
  local shortcut="$DESKTOP/$app_name.app"
  local escaped_runtime escaped_script

  escaped_runtime="'$RUNTIME'"
  escaped_script="'$RUNTIME/civ5-profile-switch.sh'"

  if [[ -d "$app" ]]; then
    local stamp
    stamp="$(date +%Y%m%d-%H%M%S)"
    ditto "$app" "$BACKUP_DIR/$app_name-$stamp.app"
  fi

  rm -rf "$app"
  osacompile -o "$app" <<OSA
on run
  try
    do shell script "CIV5_PROFILE_ROOT=$escaped_runtime $escaped_script $command"
    display notification "$notice" with title "$app_name"
  on error errText number errNum
    display dialog "$app_name could not start:" & return & return & errText buttons {"OK"} default button "OK" with icon stop
  end try
end run
OSA

  if [[ -f "$icon" ]]; then cp "$icon" "$app/Contents/Resources/applet.icns"; fi
  /usr/libexec/PlistBuddy -c "Set :CFBundleName $app_name" "$app/Contents/Info.plist" >/dev/null 2>&1 || true
  /usr/libexec/PlistBuddy -c "Add :CFBundleDisplayName string $app_name" "$app/Contents/Info.plist" >/dev/null 2>&1 || \
    /usr/libexec/PlistBuddy -c "Set :CFBundleDisplayName $app_name" "$app/Contents/Info.plist" >/dev/null 2>&1 || true
  /usr/libexec/PlistBuddy -c "Set :CFBundleIdentifier local.civ5.$bundle_suffix" "$app/Contents/Info.plist" >/dev/null 2>&1 || true
  /usr/bin/codesign --force --sign - "$app" >/dev/null 2>&1 || true
  touch "$app"
  ln -sfn "$app" "$shortcut"
}

if [[ -f "$ICON_SRC" ]]; then
generate_icon "Stable" "22c55e" "$ROOT/assets/CivVStableBuild.icns"
generate_icon "Risky" "ef4444" "$ROOT/assets/CivVRiskyBuild.icns"
fi

make_app "Civ V Stable Build" "stable-launch" "stablebuild" "$ROOT/assets/CivVStableBuild.icns" "Stable build selected. Direct launching Civ V."
make_app "Civ V Risky Build" "unstable-launch" "riskybuild" "$ROOT/assets/CivVRiskyBuild.icns" "Risky build selected. Direct launching Civ V."

if [[ -d "$OLD_APP" ]]; then
  stamp="$(date +%Y%m%d-%H%M%S)"
  legacy_backup="$BACKUP_DIR/Civ V Mod Profiles-legacy-$stamp.app"
  ditto "$OLD_APP" "$legacy_backup"
  rm -rf "$OLD_APP"
  echo "Archived and removed legacy menu app: $legacy_backup"
fi

echo "Direct Civ V build buttons installed:"
echo "- $DESKTOP/Civ V Stable Build.app"
echo "- $DESKTOP/Civ V Risky Build.app"
