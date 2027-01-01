# RimWorld Baller Setup — May 2026

RimWorld 1.6 with all 5 DLCs (Royalty, Ideology, Biotech, Anomaly, Odyssey). Vanilla combat. Kitchen-sink maximalist. Goal: ~150 active mods.

**Decisions locked in:**
- Vehicles: **IN** (Vehicle Framework + Vanilla Vehicles Expanded)
- Save Our Ship 2: **OUT** (Odyssey covers space layer in 1.6)
- Prepare Carefully: **IN** (was in previous setup; known PC + VE Genetics save-corruption risk accepted)
- Previous 70-mod ModsConfig: resurrected first via RimSort "Re-subscribe", then baller additions layered on top.

## Workflow

1. **Steam (running)** → subscribe in two waves (script below)
2. **RimSort** (installed at `/Applications/RimSort.app`) → auto-sort load order + activate curated subset
3. Launch RimWorld → New colony

Subscribe with `./rimworld-subscribe.sh` — opens each Workshop page in Steam with a small delay so you can hammer Subscribe.

---

## Tier 0 — Foundations (load first, always)

Pure infrastructure. Other mods depend on these.

| Mod | Why |
|---|---|
| Harmony | C# patching backbone. Loads above Core. ID `2009463077` |
| Prepatcher | Required by Performance Fish. ID `2934420800` |
| Fishery | Required by Performance Fish. ID `3357374778` |
| HugsLib | Shared library for tons of QoL mods. ID `818773962` |
| Vanilla Expanded Framework (VEF) | Required by all VE mods. ID `2023507013` |
| Humanoid Alien Races | Required by most alien race content. ID `839005762` |

## Tier 1 — Performance (1.6-aware)

RimWorld 1.6 already ships built-in stat caching + variable tick rate, so we **skip RocketMan** (controversial in 1.6 — known to break psycasts) and lean on the gentler stack.

| Mod | Why |
|---|---|
| Performance Fish (1.6) | Patches inefficient methods. Compatible with VE. ID `3357374652` (or community 1.6 fork if Workshop version stale) |
| Performance Optimizer | +20-35% TPS in modded games. ID `2664723367` |
| Performance - Slower Pawn Tick Rate | Off-camera pawns update less. ID `3524116050` |
| Dubs Performance Analyzer | Profiler — find which mod is eating your TPS. ID `2038874626` |
| Adaptive TPS | Throttles when game is paused/zoomed out. ID `3481793834` |
| Graphics Settings+ | Lower-res textures = lower VRAM. ID `1561387055` |
| Better Loading | Faster game startup. ID `2733839845` |

## Tier 2 — Quality of Life (the daily essentials)

| Mod | Why |
|---|---|
| Allow Tool | Bulk forbid/allow, urgent haul, finish off. ID `761421485` |
| Pick Up And Haul | Pawns carry multiple items per haul trip. ID `1279012058` |
| Common Sense | AI makes fewer dumb decisions. ID `1561769193` |
| RimHUD | Big info pane for selected pawn. ID `1508850027` |
| Achtung! | Better squad/work commands. ID `730936602` |
| Defensive Positions - Forked | Save/restore pawn positions during raids. ID `3550360467` |
| Numbers | Sortable table view for pawns/animals. ID `1414302925` |
| Smart Speed | Granular game speed control. ID `1504723424` |
| Replace Stuff | Rebuild walls of new material without deconstructing. ID `1372003680` |
| While You're Up | Pawns haul on the way to other jobs. ID `2120993965` |
| QualityBuilder Unofficial 1.6 | Best builder always builds, normal pawns repair. ID `3512466087` |
| Map Preview | Preview map terrain before settling. ID `2800857642` |
| Colony Manager | Auto-set targets for hunting/cutting/livestock. ID `2278449977` |
| Cleaning Area Relaunched | Restrict cleaning zones. ID `3496551856` |
| Dubs Mint Menus | Reskinned bills/research/architect menus. ID `1446523594` |
| Dubs Mint Minimap | Minimap. ID `2826922787` |
| Mod Manager | (Optional — RimSort replaces this for us) |
| Better ModMismatch Window | Cleaner UI on save load. ID `1505914869` |
| CM Color Coded Mood Bar | At-a-glance mood. ID `2006605356` |
| Snap Out! | Talk pawns out of mental breaks. ID `1319782555` |
| Compact Hediffs | Tidier injury list. ID `2031734067` |
| Bionic icons | Visual icons on bionic items. ID `1677616980` |
| Designator Shapes | Draw rectangles/circles for orders. ID `1235181370` |
| Character Editor | Mid-game tweak pawns. ID `1874644848` |
| MinifyEverything | Move any furniture without deconstructing. ID `872762753` |
| Damage Indicators | Floating damage numbers. ID `2016331497` |
| Death Rattle Continued | Critical-injury pawns last longer. ID `2896207870` |
| Better Workbench Management | Bill filters that actually work. ID `935982361` |
| Smarter Construction | Pawns don't trap themselves walling. ID `2202185773` |
| Architect Icons | Icons on the architect menu. ID `1195427067` |

## Tier 3 — Vanilla Expanded suite (the maximalist bulk)

Subscribe to **[Vanilla Expanded official collection](https://steamcommunity.com/workshop/filedetails/?id=1884025115)** — bulk-downloads everything Oskar's team ever made (~80 mods). Then **selectively activate** in RimSort following Oskar's own warning: do NOT enable all at once.

**Curated VE activation list** for the Vanilla++ kitchen-sink playthrough:

**Cores (always enable):**
- Vanilla Expanded Framework
- Vanilla Factions Expanded - Core
- Vanilla Psycasts Expanded
- Vanilla Genetics Expanded
- Vanilla Ideology Expanded - Memes and Structures
- Vanilla Storytellers Expanded
- Vanilla Events Expanded
- Vanilla Quests Expanded
- Vanilla Outposts Expanded
- Vanilla Backgrounds Expanded
- Vanilla Achievements Expanded

**Factions (pick 4-6, not all — they fight for world tiles):**
- Vanilla Factions Expanded - Pirates
- Vanilla Factions Expanded - Mechanoids
- Vanilla Factions Expanded - Insectoids 2
- Vanilla Factions Expanded - Tribals
- Vanilla Factions Expanded - Medieval 2 *(skip if doing pure sci-fi)*
- Vanilla Factions Expanded - Vikings *(optional flavor)*
- Vanilla Factions Expanded - Classical *(optional flavor)*

**Races (enable all — they're balanced as a bundle):**
- Vanilla Races Expanded - Sanguophage
- Vanilla Races Expanded - Hussar
- Vanilla Races Expanded - Highmate
- Vanilla Races Expanded - Genie
- Vanilla Races Expanded - Pigskin
- Vanilla Races Expanded - Android
- Vanilla Races Expanded - Saurid
- Vanilla Races Expanded - Lycanthrope
- Vanilla Races Expanded - Phytokin
- Vanilla Races Expanded - Fungoid
- Vanilla Races Expanded - Insector

**Content packs (enable all):**
- Vanilla Furniture Expanded *(+ all sub-modules: Power, Production, Security, Medical, Spacer, Architect, Farming, Art, Props & Decor)*
- Vanilla Apparel Expanded *(+ Accessories)*
- Vanilla Weapons Expanded *(+ Laser, Heavy Weapons, Tribal, Grenades, Quickdraw)*
- Vanilla Plants Expanded *(+ Mushrooms, More Plants)*
- Vanilla Cooking Expanded *(+ Sushi, Stews)*
- Vanilla Brewing Expanded *(+ Coffees and Teas)*
- Vanilla Books Expanded
- Vanilla Animals Expanded *(+ Endangered, Caves, Arid, Tundra, Boreal Forest, Tropical Rainforest)*

## Tier 4 — Alpha series (Sarg Bjornson — sister-team to VE)

| Mod | Why |
|---|---|
| Alpha Animals | ~150 unique animals across biomes. ID `1541721856` |
| Alpha Biomes | New biomes (alien, geothermal, etc). ID `1841354677` |
| Alpha Genes | More xenotype building blocks. ID `2891845502` |
| Alpha Memes | More ideology memes. ID `2661356814` |
| Alpha Mechs | More mech variants. ID `2973169158` |
| Alpha Books | Real-text in-game books. ID `3403180654` |
| Alpha Implants | Sci-fi cybernetics. ID `3275091331` |
| Alpha Crafts | New crafting trees. ID `3382446150` |
| Alpha Prefabs | Spaceship-style prefab buildings. ID `3070780021` |
| Alpha Skills | Skill subspecializations. ID `3448953006` |

## Tier 5 — Big content adds

| Mod | Why |
|---|---|
| Medieval Overhaul | Big medieval tech tree (compatible w/ guns). ID `3219596926` |
| Hospitality | Visitors can rent rooms. ID `753498552` |
| Rim of Madness - Bones | Skeletons, ossuaries, necromancy. ID `1557649165` |
| RimWorld of Magic | Wizards/clerics/druids classes. ID `1201382956` |
| Children, School and Learning - Continued | School system. ID `2559522384` |
| Misc. Robots | Cleaning/hauling bots. ID `724602224` |
| Android Tiers Reforged | Buildable androids tech tree. ID `3017228040` |
| LWM's Deep Storage | Stack things in shelves. ID `1617282896` |
| Dub's Bad Hygiene | Plumbing, toilets, showers. ID `836308268` |
| Realistic Rooms Rewritten | Smaller room size requirements. ID `2034742986` |

## Tier 6 — Biomes & visuals

| Mod | Why |
|---|---|
| Biomes! Core | Required by Biomes! family. ID `2038001322` |
| Biomes! Caverns | Underground biome. ID `2289489078` |
| Biomes! Islands | Tropical islands. ID `2038001322` |
| Biomes! Oasis | Oasis biome. ID `2038001322` |
| Biomes! Prehistoric | Dinosaurs etc. ID `2038001322` |
| Geological Landforms | More varied terrain (cliffs, atolls, valleys). ID `2773099263` |
| Map Designer | Tweak terrain density. ID `1542399915` |
| Nature is Beautiful | Texture overhaul for nature. ID `1786145673` |
| Camera+ | Better zoom. ID `867467808` |
| Ambient Rim | Ambient audio improvements. ID `3158997430` |
| Vanilla Textures Expanded | HD vanilla replacements. ID `2016436324` |
| Show Hair With Hats | What it says. ID `2278282044` |

---

## Active count estimate

- Tier 0: 6
- Tier 1: 7
- Tier 2: ~32
- Tier 3 (curated VE activation): ~60
- Tier 4: 10
- Tier 5: 11
- Tier 6: 12

**Total active: ~138 mods.** Room to grow to 160-200 by enabling more VE submodules or adding Alpha+/lore content from the Workshop.

## Load order (RimSort handles automatically)

Rough order: Harmony → Core → Royalty → Ideology → Biotech → Anomaly → Odyssey → Prepatcher → Fishery → HugsLib → VEF → Performance Fish → Humanoid Alien Races → VE Cores → VE Factions → VE Races → VE Content → Alpha series → Other content → QoL → Performance Optimizer (last).

RimSort's "Sort" button does this for you using community-maintained ruleset.
