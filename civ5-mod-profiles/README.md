# Civilization V Mod Profiles for Mac

[Project overview](https://prismet.xyz/work/civ5-mod-profiles.html) · [Historical profile notes](PROFILE-NOTES.md)

The July 2026 launcher switches between Stable, Risky and Vanilla on the Steam edition of Civilization V. It replaces the available mod files. You still select the active mods in the game.

## Inspect and prepare

Run `./civ5-profile-switch.sh status` to inspect the current profile. Each folder under [profiles](profiles) lists the original mod names. Create the three directories below, then place your own extracted mods in the stable and experimental folders. Leave the vanilla folder empty.

```sh
mkdir -p profiles/{stable,unstable-native,vanilla}/MODS
```

Quit the game and back up your mods and saves before switching. `./civ5-profile-switch.sh stable` backs up and replaces the live MODS directory, then moves the cache to a backup folder. The other choices are `unstable` and `vanilla`. Use `./tests/direct-launch.sh` for a mock launch with a temporary home directory.

## Launcher variants

- [Direct buttons](build-direct-launchers.sh) installs Stable and Risky apps and Desktop shortcuts. It archives the older menu app. Optional custom icons need a local `assets/launcher-icon.png` and Python with Pillow.
- [Native menu](build-native-launcher.sh) builds the earlier Swift interface using the macOS command-line tools. An earlier AppleScript menu is also included.

Both installers replace their installed copies. Review them before running. Launch commands change launcher preferences and may restore the Steam app's original executable setting, remove a legacy wrapper and re-sign the modified game bundle. The switch commands without a launch suffix leave the bundle alone.

The published copy uses portable paths, optional icons and a preferences stub for the smoke test. Game files, third-party mods, artwork, screenshots and local backups are excluded.
