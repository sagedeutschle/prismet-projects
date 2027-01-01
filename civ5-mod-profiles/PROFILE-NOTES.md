# Civilization V profile notes, July 2026

Winner for native Mac Civ V: `Yet (not) Another Earth Maps Pack (v 22)`.

Reason: it is the largest practical Civ V Earth-map candidate found that is also Mac-safe and broadly documented. Its metadata advertises `Giant Earth (180x96)`, while the actual `Earth_Giant_blank.Civ5Map` header reads width `180`, height `94`. Later community references also describe the Giant Earth map as `180x94`. Either way, it sits at the known practical Civ V ceiling rather than the normal Huge `128x80` range.

Installed map choice:

- Enable `Yet (not) Another Earth Maps Pack`.
- Go through `Single Player -> Custom Game`, not the normal setup flow.
- Pick the Giant Earth option from the YnAEMP setup screen.
- Start with a conservative player count for the first validation game. Huge Earth plus too many civs and city-states is the fastest path to late-game turn-time pain or crashes.

Runner-ups checked but not installed:

- `Super Accurate Giant Earth Map Pack (v 1)`: 180x90, smaller than YnAEMP Giant Earth, Steam flags it incompatible, and recent comments report crash/resource problems.
- `Play The World Extended (Gods and Kings Edition) (v 3)`: 180x94 scenario fork based on Gedemon's Giant Earth, but it is not larger than YnAEMP and is a narrower G&K-era scenario package.
- Civ3/Freeciv giant Earth maps: some are much larger, including 256x256 and beyond, but they are for different games and are not usable as native Civ V mods.

## Hard Compatibility Rules

Native Mac Civ V can use many XML, SQL, Lua, UI, map, and DLC-style mods.

Native Mac Civ V should not use mods that require a Windows gamecore DLL. This rules out the native-Mac install of:

- Vox Populi / Community Patch DLL
- Smart AI
- YnAEMP 34/43/60 civ DLL variants
- most Windows-only multiplayer modpacks built around replacement DLLs

Vox Populi is still one of the best Civ V overhaul experiences overall, but on this Mac it belongs in an optional Windows-prefix/Parallels/CrossOver experiment, not the native Steam Mac install. For the native install, the stable suite should stay non-DLL.

## Recommended Native Mac Suite

### Tier 0: Clean Baseline

Install no mods first. Launch once, start a tiny test game, exit, then keep this as the known-good baseline. If anything crashes here, fix the base port before adding mods.

Recommended in-game baseline:

- Use default graphics first, matching Aspyr guidance.
- Keep map size Standard or smaller for the first validation game.
- Enable Quick Combat and Quick Movement before adding animation mods.
- Avoid huge Earth maps until the modded setup has passed smaller tests.

### Tier 1: Stable Quality of Life

These are the strongest candidates for the default native-Mac setup:

1. Enhanced User Interface v1.30m
   - Source: CivFanatics
   - Type: DLC-style UI replacement
   - Why: fewer clicks, better tooltips, better information density, no gameplay changes, no savegame effect, achievements can still work.
   - Install note: this does not go in `MODS` like normal mods. It normally installs under the app's DLC area as `UI_bc1`.

2. Info Addict
   - Source: Steam Workshop / CivFanatics
   - Type: Lua/UI information mod
   - Why: historical graphs, factbook, relationship graph, trade-screen access.
   - Save rule: it must be enabled when a game starts and remain enabled for that save, because it records data over time.

3. Faster Aircraft Animations v3
   - Source: CivFanatics / Steam Workshop
   - Type: SQL/QoL animation speed mod
   - Why: reduces late-game air-combat slog.
   - Save rule: listed as not affecting savegames.

4. Ingame Editor
   - Source: CivFanatics / Steam Workshop / SourceForge
   - Type: Lua editor/debug/sandbox tool
   - Why: excellent for map/scenario testing and research.
   - Default posture: keep installed but disabled unless needed. It is powerful and not needed for normal play.

### Tier 2: Optional Native Balance

1. XML Only Quick Balance Mod v10
   - Source: CivFanatics
   - Release: first released December 1, 2025; last update January 18, 2026
   - Type: XML-only BNW balance mod built for native Linux/Mac users with no DLL files
   - Why: the rare current balance mod that explicitly fits the native Mac constraint.
   - Caveat: intended for Quick speed. Do not mix into the default baseline until Tier 1 is proven stable.

### Tier 3: Pretty But Riskier

1. R.E.D. Modpack
   - Source: Steam Workshop / CivFanatics
   - Type: visual scale, formation, and unit diversity
   - Why: Civ V looks better.
   - Status: installed only in the `unstable-native` profile.
   - Risk: extra models/textures can create graphical corruption or memory pressure.

2. YnAEMP / Earth maps
   - Source: CivFanatics
   - Type: large maps and true-start-location setups
   - Why: great for scenario play.
   - Status: `Yet (not) Another Earth Maps Pack (v 22)` is now installed.
   - Risk: huge maps and many civs are late-game crash/turn-time accelerants. Avoid DLL variants on native Mac.

## Installation Discipline

Use three phases for each mod:

1. Download into `downloads`.
2. Extract into `staging`.
3. Install into either live `MODS` or the app DLC folder after checking for forbidden files.

Do not dump archives directly into the live mod folder. Civ V wants extracted mod folders, not compressed `.civ5mod`, `.7z`, `.zip`, or `.rar` archives.

Before changing an active mod stack:

1. Quit Civ V.
2. Run `./clear-civ5-cache.sh`.
3. Install or remove the mod.
4. Start a new test game.

Do not update mods mid-save unless the mod explicitly says it is safe.

## Source Notes

- Aspyr confirms the Steam Mac Civ V build is 64-bit and recommends default graphics settings for best stability: https://support.aspyr.com/hc/en-us/articles/360020548611-Civilization-V-Mac-FAQ
- CivFanatics' modern Mac thread says the Steam Mac version can use Workshop mods without the old script hacks: https://forums.civfanatics.com/threads/new-installing-mods-on-civ5-for-mac.549272/
- CivFanatics' older Mac guide remains useful for manual extraction and `.civ5mod` handling: https://forums.civfanatics.com/threads/installing-mods-on-civ5-for-mac.477763/
- CivFanatics and the Vox Populi repository show Community Patch / Vox Populi depends on a gamecore DLL, which blocks native Mac use: https://github.com/LoneGazebo/Community-Patch-DLL and https://forums.civfanatics.com/threads/final-say-can-the-modpacks-work-on-the-mac.650560/
- Enhanced User Interface source: https://forums.civfanatics.com/resources/civ5-enhanced-user-interface.24303/
- Info Addict source: https://forums.civfanatics.com/threads/info-addict.391069/
- Ingame Editor source: https://forums.civfanatics.com/threads/ingame-editor.436912/
- Faster Aircraft Animations source: https://forums.civfanatics.com/resources/faster-aircraft-animations-v-3.19675/
- XML Only Quick Balance Mod source: https://forums.civfanatics.com/resources/xml-only-quick-balance-mod.32594/
- R.E.D. Modpack source: https://steamcommunity.com/sharedfiles/filedetails/?id=76153116
- Yet (not) Another Earth Maps Pack source: https://steamcommunity.com/sharedfiles/filedetails/?id=77138438
- YnAEMP CivFanatics source: https://forums.civfanatics.com/resources/tsl-yet-not-another-earth-maps-pack-v-22.15875/
- Civ V maximum functional map-size discussion: https://forums.civfanatics.com/threads/maximum-functional-map-size.440852/
- Super Accurate Giant Earth Map source: https://steamcommunity.com/sharedfiles/filedetails/?id=98560373
- Play The World Extended source: https://steamcommunity.com/sharedfiles/filedetails/?id=80485744
